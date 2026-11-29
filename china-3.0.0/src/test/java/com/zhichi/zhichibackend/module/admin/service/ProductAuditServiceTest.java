package com.zhichi.zhichibackend.module.admin.service;

import com.zhichi.zhichibackend.common.api.PageResult;
import com.zhichi.zhichibackend.common.audit.AdminAuditMapper;
import com.zhichi.zhichibackend.common.audit.AdminOperationLogger;
import com.zhichi.zhichibackend.common.auth.Identity;
import com.zhichi.zhichibackend.common.exception.BizException;
import com.zhichi.zhichibackend.common.exception.ErrorCode;
import com.zhichi.zhichibackend.config.MediaProperties;
import com.zhichi.zhichibackend.module.admin.dto.ProductAuditQuery;
import com.zhichi.zhichibackend.module.admin.dto.ProductAuditRequest;
import com.zhichi.zhichibackend.module.media.service.MediaUrlResolver;
import com.zhichi.zhichibackend.module.product.mapper.ProductWriteMapper;
import com.zhichi.zhichibackend.module.product.service.ProductManageService;
import com.zhichi.zhichibackend.module.product.service.ProductManageServiceTest;
import com.zhichi.zhichibackend.module.product.vo.ProductManageVO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * {@link ProductAuditService} 单测（P3 / L2）。
 *
 * <p>审核是"平台唯一能把作品变成在售状态"的入口，因此测试重点不是"能改状态"，
 * 而是六条不能破的边界：
 * <ol>
 *   <li><b>只有 pending 可审</b>：draft 未经提审直接通过 = 绕过审核；on_sale/rejected 重复审核 = 覆盖既有结论；</li>
 *   <li><b>驳回必须有原因</b>：空原因会让商家卡在 rejected 且不知道改什么；</li>
 *   <li><b>并发不覆盖</b>：源状态谓词影响 0 行必须 409，而不是"最后写赢"；</li>
 *   <li><b>留痕两处</b>：业务流水（商家可见）+ {@code product.audit} 审计（管理员可追责）；</li>
 *   <li><b>审计失败即回滚</b>：{@code logRequired} 抛异常必须向上传播，不允许"审核成功但无审计"；</li>
 *   <li><b>通过后 C 端可见</b>：靠 status=on_sale 的既有读侧过滤，不需要额外同步。</li>
 * </ol>
 */
class ProductAuditServiceTest {

    private static final long ADMIN_ID = 119L;

    /** 身份只来自登录态；审核端固定为管理员账号。 */
    private static final Identity ADMIN = new Identity() {
        @Override
        public long id() {
            return ADMIN_ID;
        }

        @Override
        public String userNo() {
            return "T100003";
        }

        @Override
        public List<String> roles() {
            return List.of("admin");
        }

        @Override
        public boolean hasRole(String role) {
            return "admin".equals(role);
        }

        @Override
        public String jti() {
            return "admin-jti";
        }
    };

    private StubAuditMapper auditMapper;
    private ProductManageServiceTest.StubMapper mapper;
    private ProductAuditService service;

    @BeforeEach
    void setUp() {
        MediaProperties properties = new MediaProperties();
        mapper = new ProductManageServiceTest.StubMapper();
        // 审核端不校验店铺归属（detailForAdmin 不走 ShopGuard），故 guard / mediaService 传 null
        ProductManageService manageService = new ProductManageService(
                mapper, null, null, new MediaUrlResolver(properties), ADMIN);
        auditMapper = new StubAuditMapper();
        service = new ProductAuditService(
                mapper, manageService, new AdminOperationLogger(auditMapper, ADMIN), ADMIN);
    }

    /* ============================================================
     * 1. 审核通过
     * ============================================================ */

    @Test
    @DisplayName("pending → on_sale：置位 published_at、写流水、写 product.audit 审计")
    void approveMovesPendingToOnSale() {
        seed(1001L, "pending");

        ProductManageVO vo = service.decide(1001L, req("approve", null));

        assertThat(vo.getStatus()).isEqualTo("on_sale");
        assertThat(vo.getPublishedAt()).isNotBlank();
        // 业务流水：一条 pending 前置（seed 未写）+ 本次通过
        List<ProductWriteMapper.StatusLog> logs = mapper.statusLogs();
        assertThat(logs).hasSize(1);
        assertThat(logs.get(0).getFromStatus()).isEqualTo("pending");
        assertThat(logs.get(0).getToStatus()).isEqualTo("on_sale");
        assertThat(logs.get(0).getActorUserId()).isEqualTo(ADMIN_ID);

        // 管理审计：动作码与对象必须是总控 §5.6 登记的值
        assertThat(auditMapper.rows).hasSize(1);
        AdminAuditMapper.AuditRow audit = auditMapper.rows.get(0);
        assertThat(audit.getAction()).isEqualTo("product.audit");
        assertThat(audit.getTargetType()).isEqualTo("product");
        assertThat(audit.getTargetId()).isEqualTo("P1001");
        assertThat(audit.getBeforeJson()).contains("pending");
        assertThat(audit.getAfterJson()).contains("on_sale");
    }

    @Test
    @DisplayName("通过时带备注：备注进流水，便于事后解释")
    void approveWithNoteRecordsNote() {
        seed(1002L, "pending");

        service.decide(1002L, req("approve", "图片清晰，工艺描述完整"));

        assertThat(mapper.statusLogs().get(0).getNote()).contains("图片清晰");
    }

    @Test
    @DisplayName("兼容 approved / rejected 两种写法（与入驻审批口径一致）")
    void acceptsPastTenseDecision() {
        seed(1003L, "pending");
        assertThat(service.decide(1003L, req("approved", null)).getStatus()).isEqualTo("on_sale");
    }

    /* ============================================================
     * 2. 驳回
     * ============================================================ */

    @Test
    @DisplayName("pending → rejected：原因落流水，且详情回带 rejectReason")
    void rejectStoresReason() {
        seed(1004L, "pending");

        ProductManageVO vo = service.decide(1004L, req("reject", "主图不是实物拍摄，请重新上传"));

        assertThat(vo.getStatus()).isEqualTo("rejected");
        assertThat(vo.getRejectReason()).isEqualTo("主图不是实物拍摄，请重新上传");
        assertThat(mapper.statusLogs().get(0).getNote()).isEqualTo("主图不是实物拍摄，请重新上传");
        assertThat(auditMapper.rows.get(0).getAfterJson()).contains("rejected");
    }

    @Test
    @DisplayName("驳回必须给原因：空/空白一律 400，不落库、不写审计")
    void rejectWithoutReasonIsRejected() {
        seed(1005L, "pending");

        BizException e = assertThrows(BizException.class,
                () -> service.decide(1005L, req("reject", "   ")));
        assertThat(e.getErrorCode()).isEqualTo(ErrorCode.INVALID_PARAM);
        assertThat(mapper.statusLogs()).isEmpty();
        assertThat(auditMapper.rows).isEmpty();
        assertThat(mapper.selectManageDetail(1005L).getStatus()).isEqualTo("pending");
    }

    @Test
    @DisplayName("驳回原因超过 512 字 → 400（与流水表列宽对齐，避免落库截断）")
    void rejectReasonTooLong() {
        seed(1006L, "pending");
        String longNote = "长".repeat(ProductAuditRequest.MAX_NOTE + 1);

        BizException e = assertThrows(BizException.class,
                () -> service.decide(1006L, req("reject", longNote)));
        assertThat(e.getErrorCode()).isEqualTo(ErrorCode.INVALID_PARAM);
    }

    /* ============================================================
     * 3. 非法决策 / 非法源状态
     * ============================================================ */

    @Test
    @DisplayName("decision 缺失或非法 → 400")
    void unknownDecision() {
        seed(1007L, "pending");

        assertThat(assertThrows(BizException.class, () -> service.decide(1007L, req(null, null)))
                .getErrorCode()).isEqualTo(ErrorCode.INVALID_PARAM);
        assertThat(assertThrows(BizException.class, () -> service.decide(1007L, req("pass", null)))
                .getErrorCode()).isEqualTo(ErrorCode.INVALID_PARAM);
        assertThat(assertThrows(BizException.class, () -> service.decide(1007L, null))
                .getErrorCode()).isEqualTo(ErrorCode.INVALID_PARAM);
    }

    @Test
    @DisplayName("草稿不能直接审核通过（绕过提审）→ 409")
    void draftCannotBeApproved() {
        seed(1008L, "draft");

        BizException e = assertThrows(BizException.class,
                () -> service.decide(1008L, req("approve", null)));
        assertThat(e.getErrorCode()).isEqualTo(ErrorCode.CONFLICT);
        assertThat(e.getMessage()).contains("待审核");
        assertThat(mapper.selectManageDetail(1008L).getStatus()).isEqualTo("draft");
    }

    @Test
    @DisplayName("已下架的作品必须由商家重新提审，管理员不能直接上架 → 409")
    void offShelfCannotBeApproved() {
        seed(1009L, "off_shelf");

        assertThat(assertThrows(BizException.class, () -> service.decide(1009L, req("approve", null)))
                .getErrorCode()).isEqualTo(ErrorCode.CONFLICT);
        assertThat(mapper.selectManageDetail(1009L).getStatus()).isEqualTo("off_shelf");
    }

    @Test
    @DisplayName("重复审核：已在售的作品再通过/再驳回 → 409，且不产生第二条流水")
    void repeatedAuditIsRejected() {
        seed(1010L, "pending");
        service.decide(1010L, req("approve", null));

        assertThat(assertThrows(BizException.class, () -> service.decide(1010L, req("approve", null)))
                .getErrorCode()).isEqualTo(ErrorCode.CONFLICT);
        assertThat(assertThrows(BizException.class, () -> service.decide(1010L, req("reject", "再驳一次")))
                .getErrorCode()).isEqualTo(ErrorCode.CONFLICT);

        assertThat(mapper.statusLogs()).hasSize(1);
        assertThat(mapper.selectManageDetail(1010L).getStatus()).isEqualTo("on_sale");
    }

    @Test
    @DisplayName("作品不存在 → 404")
    void missingProduct() {
        assertThat(assertThrows(BizException.class, () -> service.decide(9999L, req("approve", null)))
                .getErrorCode()).isEqualTo(ErrorCode.NOT_FOUND);
    }

    /* ============================================================
     * 4. 并发
     * ============================================================ */

    @Test
    @DisplayName("并发审核：源状态谓词影响 0 行 → 409，不覆盖别人刚完成的审核")
    void concurrentAuditLosesRace() {
        seed(1011L, "pending");
        // 模拟"另一个管理员在我读完之后、更新之前已经通过"：UPDATE ... AND status='pending' 落空
        ProductManageServiceTest.StubMapper racing = new ProductManageServiceTest.StubMapper() {
            @Override
            public int updateStatusFrom(long id, String from, String to,
                                        LocalDateTime publishedAt, boolean fillPublished) {
                return 0;
            }
        };
        racing.put(row(1011L, "pending"));
        MediaProperties properties = new MediaProperties();
        ProductManageService manageService = new ProductManageService(
                racing, null, null, new MediaUrlResolver(properties), ADMIN);
        ProductAuditService raceService = new ProductAuditService(
                racing, manageService, new AdminOperationLogger(auditMapper, ADMIN), ADMIN);

        BizException e = assertThrows(BizException.class,
                () -> raceService.decide(1011L, req("approve", null)));
        assertThat(e.getErrorCode()).isEqualTo(ErrorCode.CONFLICT);
        assertThat(e.getMessage()).contains("请刷新");
        assertThat(auditMapper.rows).isEmpty();
    }

    /* ============================================================
     * 5. 审计失败必须回滚
     * ============================================================ */

    @Test
    @DisplayName("审计写失败：异常向上抛（由事务回滚），不允许审核成功但无审计")
    void auditFailurePropagates() {
        seed(1012L, "pending");
        auditMapper.fail = true;

        assertThrows(RuntimeException.class, () -> service.decide(1012L, req("approve", null)));
    }

    /* ============================================================
     * 6. 列表 / 详情
     * ============================================================ */

    @Test
    @DisplayName("审核队列：跨店铺、按状态筛选、关键词匹配店铺名、分页")
    void listFiltersAcrossShops() {
        seed(1021L, "pending", 19L, "青花缠枝莲纹瓶", "景德镇云窑");
        seed(1022L, "pending", 1L, "汝窑天青釉洗", "汝州老窑");
        seed(1023L, "on_sale", 1L, "青花山水茶罐", "汝州老窑");

        ProductAuditQuery q = new ProductAuditQuery();
        q.setStatus("pending");
        PageResult<ProductManageVO> page = service.list(q);
        assertThat(page.getTotal()).isEqualTo(2);
        assertThat(page.getList()).extracting(ProductManageVO::getShopName)
                .containsExactlyInAnyOrder("景德镇云窑", "汝州老窑");

        // 跨店铺的关键词搜索（能命中店铺名，说明 SQL 里 JOIN 了 shop）
        ProductAuditQuery byShopName = new ProductAuditQuery();
        byShopName.setKeyword("景德镇");
        assertThat(service.list(byShopName).getTotal()).isEqualTo(1);

        // 按店铺收口
        ProductAuditQuery byShop = new ProductAuditQuery();
        byShop.setShopId(1L);
        assertThat(service.list(byShop).getTotal()).isEqualTo(2);

        // 分页
        ProductAuditQuery paged = new ProductAuditQuery();
        paged.setStatus("pending");
        paged.setPageSize(1);
        paged.setPage(2);
        PageResult<ProductManageVO> second = service.list(paged);
        assertThat(second.getTotal()).isEqualTo(2);
        assertThat(second.getList()).hasSize(1);
    }

    @Test
    @DisplayName("非法状态筛选 → 400（不静默返回空列表）")
    void listRejectsUnknownStatus() {
        ProductAuditQuery q = new ProductAuditQuery();
        q.setStatus("waiting");
        assertThat(assertThrows(BizException.class, () -> service.list(q)).getErrorCode())
                .isEqualTo(ErrorCode.INVALID_PARAM);
    }

    @Test
    @DisplayName("审核详情：带全部审核历史（管理员要能看出被驳回几次、每次原因）")
    void detailCarriesAuditHistory() {
        seed(1031L, "pending");
        service.decide(1031L, req("reject", "缺少窑口信息"));

        ProductManageVO vo = service.detail(1031L);
        assertThat(vo.getAuditLogs()).hasSize(1);
        ProductManageVO.AuditLog log = vo.getAuditLogs().get(0);
        assertThat(log.getFromStatus()).isEqualTo("pending");
        assertThat(log.getToStatus()).isEqualTo("rejected");
        assertThat(log.getNote()).isEqualTo("缺少窑口信息");
        assertThat(log.getActorUserId()).isEqualTo(String.valueOf(ADMIN_ID));
        assertThat(log.getCreatedAt()).isNotBlank();
    }

    /* ============================================================
     * 夹具
     * ============================================================ */

    private static ProductAuditRequest req(String decision, String note) {
        return new ProductAuditRequest(decision, note);
    }

    private void seed(long id, String status) {
        seed(id, status, 19L, "作品" + id, "景德镇云窑");
    }

    private void seed(long id, String status, long shopId, String title, String shopName) {
        mapper.put(row(id, status, shopId, title, shopName));
    }

    private static ProductWriteMapper.ManageRow row(long id, String status) {
        return row(id, status, 19L, "作品" + id, "景德镇云窑");
    }

    private static ProductWriteMapper.ManageRow row(long id, String status, long shopId,
                                                    String title, String shopName) {
        ProductWriteMapper.ManageRow row = new ProductWriteMapper.ManageRow();
        row.setId(id);
        row.setProductNo("P" + id);
        row.setShopId(shopId);
        row.setShopNo("S" + shopId);
        row.setShopName(shopName);
        row.setTitle(title);
        row.setPrice(new BigDecimal("1280.00"));
        row.setStockMode("spot");
        row.setInventory(3);
        row.setSalesCount(0);
        row.setStatus(status);
        row.setSizeNote("");
        row.setThemeColorFrom("#B06550");
        row.setThemeColorTo("#7A4A3A");
        row.setCreatedAt(LocalDateTime.of(2026, 11, 12, 10, 0));
        row.setUpdatedAt(LocalDateTime.of(2026, 11, 12, 10, 0));
        return row;
    }

    /** 审计 Mapper 桩：记录写入的行，可注入失败。 */
    static class StubAuditMapper implements AdminAuditMapper {
        final List<AuditRow> rows = new ArrayList<>();
        boolean fail;

        @Override
        public int insert(AuditRow row) {
            if (fail) {
                throw new IllegalStateException("stub: audit table unavailable");
            }
            rows.add(row);
            return 1;
        }
    }
}
