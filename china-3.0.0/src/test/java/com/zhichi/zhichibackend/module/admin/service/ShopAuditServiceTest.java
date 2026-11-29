package com.zhichi.zhichibackend.module.admin.service;

import com.zhichi.zhichibackend.common.audit.AdminAuditMapper;
import com.zhichi.zhichibackend.common.audit.AdminOperationLogger;
import com.zhichi.zhichibackend.common.auth.Identity;
import com.zhichi.zhichibackend.common.exception.BizException;
import com.zhichi.zhichibackend.common.exception.ErrorCode;
import com.zhichi.zhichibackend.config.MediaProperties;
import com.zhichi.zhichibackend.module.admin.dto.QualificationReviewRequest;
import com.zhichi.zhichibackend.module.admin.dto.ShopAuditQuery;
import com.zhichi.zhichibackend.module.admin.dto.ShopStatusRequest;
import com.zhichi.zhichibackend.module.admin.mapper.AdminShopAuditMapper;
import com.zhichi.zhichibackend.module.admin.vo.AdminQualificationVO;
import com.zhichi.zhichibackend.module.admin.vo.AdminShopVO;
import com.zhichi.zhichibackend.module.media.service.MediaUrlResolver;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * {@link ShopAuditService} 单测（P3 · 店铺与匠人审核 / L2）。
 *
 * <p>覆盖六类边界：
 * <ol>
 *   <li><b>状态机只有三条合法边</b>：pending→active / active→suspended / suspended→active，其余 409；</li>
 *   <li><b>closed 显式拒绝</b>：缺动作码 + 业务规则未定，不能静默当成成功；</li>
 *   <li><b>并发不覆盖</b>：源状态谓词影响 0 行 → 409；</li>
 *   <li><b>业务流水 + 管理审计都要写</b>：shop_audit_log 给店主看，admin_operation_log 给追责用；</li>
 *   <li><b>资质只有 pending 可审</b>、驳回必须给原因、跨店 docId 一律 404；</li>
 *   <li><b>到期判定</b>：长期有效不算过期，90 天内到期才预警。</li>
 * </ol>
 */
class ShopAuditServiceTest {

    private static final long ADMIN_ID = 119L;
    private static final long SHOP_ID = 21L;

    /** 身份只来自登录态。 */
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

    private StubShopAuditMapper mapper;
    private StubAuditMapper auditMapper;
    private ShopAuditService service;

    @BeforeEach
    void setUp() {
        mapper = new StubShopAuditMapper();
        auditMapper = new StubAuditMapper();
        service = new ShopAuditService(
                mapper,
                new AdminOperationLogger(auditMapper, ADMIN),
                new MediaUrlResolver(new MediaProperties()),
                ADMIN);
    }

    /* ============================================================
     * 列表
     * ============================================================ */

    @Test
    @DisplayName("列表：非法状态 400 且不查库")
    void listRejectsIllegalStatus() {
        ShopAuditQuery query = new ShopAuditQuery();
        query.setStatus("deleted");

        BizException e = assertThrows(BizException.class, () -> service.list(query));

        assertThat(e.getErrorCode()).isEqualTo(ErrorCode.INVALID_PARAM);
        assertThat(mapper.countCalls).isZero();
    }

    @Test
    @DisplayName("列表：空集不执行分页查询，total=0 原样返回")
    void listEmptySkipsPageQuery() {
        mapper.total = 0;

        var page = service.list(new ShopAuditQuery());

        assertThat(page.getTotal()).isZero();
        assertThat(page.getList()).isEmpty();
        assertThat(mapper.selectCalls).isZero();
    }

    @Test
    @DisplayName("列表：非 active 店铺也能看见（管理端口径，不套用 C 端过滤）")
    void listIncludesNonActiveShops() {
        mapper.total = 1;
        mapper.shops = List.of(shop("suspended"));

        var page = service.list(new ShopAuditQuery());

        assertThat(page.getList()).hasSize(1);
        assertThat(page.getList().get(0).getStatus()).isEqualTo("suspended");
        assertThat(page.getList().get(0).getStatusText()).isEqualTo("已暂停");
    }

    /* ============================================================
     * 状态机
     * ============================================================ */

    @Test
    @DisplayName("active → suspended：action=suspend，写业务流水 + shop.status.change 审计")
    void suspendWritesBothTrails() {
        mapper.shopRow = shop("active");
        mapper.updateRows = 1;

        AdminShopVO vo = service.changeStatus(SHOP_ID, req("suspended", "违规上架"));

        assertThat(vo.getStatus()).isEqualTo("suspended");
        assertThat(mapper.lastAction).isEqualTo("suspend");
        assertThat(mapper.lastFrom).isEqualTo("active");
        assertThat(mapper.lastTo).isEqualTo("suspended");
        assertThat(mapper.lastNote).isEqualTo("违规上架");
        assertThat(mapper.auditLogCalls).isEqualTo(1);

        AdminAuditMapper.AuditRow audit = auditMapper.rows.get(0);
        assertThat(audit.getAction()).isEqualTo("shop.status.change");
        assertThat(audit.getTargetType()).isEqualTo("shop");
        assertThat(audit.getTargetId()).isEqualTo("S000021");
        assertThat(audit.getBeforeJson()).contains("active");
        assertThat(audit.getAfterJson()).contains("suspended").contains("suspend");
    }

    @Test
    @DisplayName("suspended → active：action=resume")
    void resumeUsesResumeAction() {
        mapper.shopRow = shop("suspended");
        mapper.updateRows = 1;

        service.changeStatus(SHOP_ID, req("active", "整改完成"));

        assertThat(mapper.lastAction).isEqualTo("resume");
        assertThat(mapper.lastFrom).isEqualTo("suspended");
    }

    @Test
    @DisplayName("pending → active：action=approve（历史待审店走同一条边）")
    void pendingToActiveUsesApprove() {
        mapper.shopRow = shop("pending");
        mapper.updateRows = 1;

        service.changeStatus(SHOP_ID, req("active", "资质齐全"));

        assertThat(mapper.lastAction).isEqualTo("approve");
    }

    @Test
    @DisplayName("active → active：409，且不写任何留痕")
    void sameStatusConflict() {
        mapper.shopRow = shop("active");

        BizException e = assertThrows(BizException.class, () -> service.changeStatus(SHOP_ID, req("active", null)));

        assertThat(e.getErrorCode()).isEqualTo(ErrorCode.CONFLICT);
        assertThat(mapper.updateCalls).isZero();
        assertThat(mapper.auditLogCalls).isZero();
        assertThat(auditMapper.rows).isEmpty();
    }

    @Test
    @DisplayName("closed：400 显式拒绝（缺动作码 + 规则待决策），不落库")
    void closedExplicitlyRejected() {
        mapper.shopRow = shop("active");

        BizException e = assertThrows(BizException.class, () -> service.changeStatus(SHOP_ID, req("closed", null)));

        assertThat(e.getErrorCode()).isEqualTo(ErrorCode.INVALID_PARAM);
        assertThat(e.getMessage()).contains("closed");
        assertThat(mapper.updateCalls).isZero();
    }

    @Test
    @DisplayName("并发：源状态谓词影响 0 行 → 409，且不写流水/审计")
    void concurrentUpdateConflict() {
        mapper.shopRow = shop("active");
        mapper.updateRows = 0;

        BizException e = assertThrows(BizException.class, () -> service.changeStatus(SHOP_ID, req("suspended", null)));

        assertThat(e.getErrorCode()).isEqualTo(ErrorCode.CONFLICT);
        assertThat(mapper.auditLogCalls).isZero();
        assertThat(auditMapper.rows).isEmpty();
    }

    @Test
    @DisplayName("店铺不存在：404")
    void shopNotFound() {
        mapper.shopRow = null;

        BizException e = assertThrows(BizException.class, () -> service.changeStatus(999L, req("active", null)));

        assertThat(e.getErrorCode()).isEqualTo(ErrorCode.NOT_FOUND);
    }

    /* ============================================================
     * 资质审核
     * ============================================================ */

    @Test
    @DisplayName("资质通过：写 reviewed_by + 审计 shop.qualification.review")
    void qualificationPassed() {
        mapper.shopRow = shop("active");
        mapper.qualification = qualification("pending");

        AdminQualificationVO vo = service.reviewQualification(SHOP_ID, 7L, qual("passed", null));

        assertThat(vo.getReviewStatus()).isEqualTo("passed");
        assertThat(mapper.lastDocStatus).isEqualTo("passed");
        assertThat(mapper.lastReviewedBy).isEqualTo(ADMIN_ID);
        assertThat(auditMapper.rows.get(0).getAction()).isEqualTo("shop.qualification.review");
        assertThat(auditMapper.rows.get(0).getTargetType()).isEqualTo("shop_qualification_document");
        assertThat(auditMapper.rows.get(0).getTargetId()).isEqualTo("7");
    }

    @Test
    @DisplayName("资质通过：返回体的 reviewedAt 取自数据库，不是应用自己造的时间（W6-0.3 回归）")
    void qualificationReturnsPersistedReviewedAt() {
        mapper.shopRow = shop("active");
        mapper.qualification = qualification("pending");
        LocalDateTime dbTime = LocalDateTime.of(2026, 11, 16, 10, 47, 31, 228_000_000);
        mapper.dbReviewedAt = dbTime;

        AdminQualificationVO vo = service.reviewQualification(SHOP_ID, 7L, qual("passed", "材料齐全"));

        // ① 必须非 null —— 修复前这里是 null（服务层用加锁时的旧行构造 VO）
        assertThat(vo.getReviewedAt()).isNotNull();
        // ② 必须等于"库里写入的那个值"，而不是 LocalDateTime.now()
        //    （若实现改成 now()，这一条会以毫秒级差异失败，从而挡住"看起来对"的实现）
        assertThat(vo.getReviewedAt()).isEqualTo(dbTime);
        // ③ 同一次回读的其它字段也必须是更新后的值
        assertThat(vo.getReviewStatus()).isEqualTo("passed");
        assertThat(vo.getReviewedBy()).isEqualTo(ADMIN_ID);
        assertThat(vo.getReviewNote()).isEqualTo("材料齐全");
        // ④ 回读走的是同一条加锁查询（不新增 Mapper 方法）
        assertThat(mapper.updateQualCalls).isEqualTo(1);
    }

    @Test
    @DisplayName("资质驳回：必须给原因")
    void qualificationRejectNeedsNote() {
        mapper.shopRow = shop("active");
        mapper.qualification = qualification("pending");

        BizException e = assertThrows(BizException.class,
                () -> service.reviewQualification(SHOP_ID, 7L, qual("rejected", null)));

        assertThat(e.getErrorCode()).isEqualTo(ErrorCode.INVALID_PARAM);
        assertThat(mapper.updateQualCalls).isZero();
    }

    @Test
    @DisplayName("资质重复审核：非 pending → 409")
    void qualificationAlreadyReviewed() {
        mapper.shopRow = shop("active");
        mapper.qualification = qualification("passed");

        BizException e = assertThrows(BizException.class,
                () -> service.reviewQualification(SHOP_ID, 7L, qual("passed", null)));

        assertThat(e.getErrorCode()).isEqualTo(ErrorCode.CONFLICT);
        assertThat(mapper.updateQualCalls).isZero();
    }

    @Test
    @DisplayName("跨店资质：docId 不属于该店 → 404（SQL 层 shop_id 再绑一次）")
    void qualificationWrongShopNotFound() {
        mapper.shopRow = shop("active");
        mapper.qualification = null;

        BizException e = assertThrows(BizException.class,
                () -> service.reviewQualification(SHOP_ID, 8L, qual("passed", null)));

        assertThat(e.getErrorCode()).isEqualTo(ErrorCode.NOT_FOUND);
    }

    @Test
    @DisplayName("资质 decision 非法：400")
    void qualificationIllegalDecision() {
        BizException e = assertThrows(BizException.class,
                () -> service.reviewQualification(SHOP_ID, 7L, qual("approve", null)));

        assertThat(e.getErrorCode()).isEqualTo(ErrorCode.INVALID_PARAM);
        assertThat(mapper.updateQualCalls).isZero();
    }

    @Test
    @DisplayName("到期判定：长期有效不算过期；90 天内到期标 expiringSoon；已过期标 expired")
    void expiryFlags() {
        mapper.shopRow = shop("active");
        mapper.qualification = qualification("pending");
        mapper.qualification.setValidUntil(LocalDate.now().plusDays(10));

        AdminQualificationVO soon = service.reviewQualification(SHOP_ID, 7L, qual("passed", null));
        assertThat(soon.getExpired()).isFalse();
        assertThat(soon.getExpiringSoon()).isTrue();

        mapper.qualification = qualification("pending");
        mapper.qualification.setValidUntil(LocalDate.now().minusDays(1));
        AdminQualificationVO expired = service.reviewQualification(SHOP_ID, 7L, qual("passed", null));
        assertThat(expired.getExpired()).isTrue();
        assertThat(expired.getExpiringSoon()).isFalse();

        mapper.qualification = qualification("pending");
        mapper.qualification.setValidUntil(null);
        AdminQualificationVO forever = service.reviewQualification(SHOP_ID, 7L, qual("passed", null));
        assertThat(forever.getExpired()).isFalse();
        assertThat(forever.getExpiringSoon()).isFalse();
    }

    /* ============================================================
     * 夹具
     * ============================================================ */

    private static ShopStatusRequest req(String to, String note) {
        return new ShopStatusRequest(to, note);
    }

    private static QualificationReviewRequest qual(String decision, String note) {
        return new QualificationReviewRequest(decision, note);
    }

    private static AdminShopAuditMapper.ShopAdminRow shop(String status) {
        AdminShopAuditMapper.ShopAdminRow row = new AdminShopAuditMapper.ShopAdminRow();
        row.setId(SHOP_ID);
        row.setShopNo("S000021");
        row.setName("测试店");
        row.setEntityType("personal");
        row.setStatus(status);
        row.setLevelCode("cert");
        row.setCity("江西·景德镇");
        row.setIsTest(false);
        row.setOwnerUserId(117L);
        row.setOwnerUserNo("U100005");
        row.setOwnerNickname("匠人");
        row.setProductCount(3);
        row.setPendingQualifications(1);
        return row;
    }

    private static AdminShopAuditMapper.QualificationRow qualification(String reviewStatus) {
        AdminShopAuditMapper.QualificationRow row = new AdminShopAuditMapper.QualificationRow();
        row.setId(7L);
        row.setShopId(SHOP_ID);
        row.setDocumentType("license");
        row.setObjectKey("shops/21/202611/license.jpg");
        row.setDocumentNo("91360200XXXX");
        row.setReviewStatus(reviewStatus);
        row.setReviewNote("");
        return row;
    }

    /** 店铺/资质 mapper 桩：只记录调用，不做 SQL 语义推断。 */
    private static class StubShopAuditMapper implements AdminShopAuditMapper {

        long total;
        List<ShopAdminRow> shops = new ArrayList<>();
        ShopAdminRow shopRow;
        QualificationRow qualification;
        int updateRows = 1;

        int countCalls;
        int selectCalls;
        int updateCalls;
        int auditLogCalls;
        int updateQualCalls;
        String lastAction;

        /**
         * 模拟数据库的 {@code CURRENT_TIMESTAMP(3)}。
         *
         * <p>资质审核的 {@code reviewed_at} 由 DB 生成，应用侧拿不到。桩必须自己"写回"这个值，
         * 否则无法验证"返回体里的 reviewedAt 来自库、而不是应用自己 now()"。
         */
        LocalDateTime dbReviewedAt = LocalDateTime.of(2026, 11, 16, 10, 47, 31, 228_000_000);
        String lastFrom;
        String lastTo;
        String lastNote;
        String lastDocStatus;
        Long lastReviewedBy;

        @Override
        public long countShops(String status, String keyword, Boolean isTest) {
            countCalls++;
            return total;
        }

        @Override
        public List<ShopAdminRow> selectShops(String status, String keyword, Boolean isTest, int offset, int limit) {
            selectCalls++;
            return shops;
        }

        @Override
        public ShopStatusRow selectShopForUpdate(long shopId) {
            if (shopRow == null) {
                return null;
            }
            ShopStatusRow row = new ShopStatusRow();
            row.setId(shopRow.getId());
            row.setShopNo(shopRow.getShopNo());
            row.setName(shopRow.getName());
            row.setStatus(shopRow.getStatus());
            row.setIsTest(shopRow.getIsTest());
            row.setOwnerUserId(shopRow.getOwnerUserId());
            return row;
        }

        @Override
        public ShopAdminRow selectShop(long shopId) {
            return shopRow;
        }

        @Override
        public int updateShopStatus(long shopId, String from, String to) {
            updateCalls++;
            lastFrom = from;
            lastTo = to;
            if (updateRows > 0 && shopRow != null) {
                shopRow.setStatus(to);
            }
            return updateRows;
        }

        @Override
        public int insertShopAuditLog(long shopId, long actorUserId, String action,
                                      String fromStatus, String toStatus, String note) {
            auditLogCalls++;
            lastAction = action;
            lastNote = note;
            return 1;
        }

        @Override
        public List<QualificationRow> selectQualifications(long shopId) {
            return qualification == null ? List.of() : List.of(copy(qualification));
        }

        /**
         * 每次返回**新对象**，模拟"从库里读一行"。
         *
         * <p>如果直接返回同一个引用，服务层"就地改对象"和"回读"就无法区分，
         * 回归测试会失去意义（W6-0.3 的 reviewedAt 修复正是靠这个区分才测得出来）。
         */
        @Override
        public QualificationRow selectQualificationForUpdate(long shopId, long docId) {
            return qualification == null ? null : copy(qualification);
        }

        private static QualificationRow copy(QualificationRow src) {
            QualificationRow row = new QualificationRow();
            row.setId(src.getId());
            row.setShopId(src.getShopId());
            row.setDocumentType(src.getDocumentType());
            row.setObjectKey(src.getObjectKey());
            row.setDocumentNo(src.getDocumentNo());
            row.setValidUntil(src.getValidUntil());
            row.setReviewStatus(src.getReviewStatus());
            row.setReviewedBy(src.getReviewedBy());
            row.setReviewedAt(src.getReviewedAt());
            row.setReviewNote(src.getReviewNote());
            row.setCreatedAt(src.getCreatedAt());
            return row;
        }

        @Override
        public int updateQualificationReview(long docId, String reviewStatus, long reviewedBy, String note) {
            updateQualCalls++;
            lastDocStatus = reviewStatus;
            lastReviewedBy = reviewedBy;
            // 模拟数据库：UPDATE 落到"存储的行"上，并把 reviewed_at 置为 DB 时间。
            // 少了这一步，服务层回读时读到的仍是旧行 —— 正是 W6-0.2.2 暴露的那个 bug 的根因。
            if (qualification != null) {
                qualification.setReviewStatus(reviewStatus);
                qualification.setReviewedBy(reviewedBy);
                qualification.setReviewNote(note);
                qualification.setReviewedAt(dbReviewedAt);
            }
            return 1;
        }
    }

    private static class StubAuditMapper implements AdminAuditMapper {
        final List<AuditRow> rows = new ArrayList<>();

        @Override
        public int insert(AuditRow row) {
            rows.add(row);
            return 1;
        }
    }
}
