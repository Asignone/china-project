package com.zhichi.zhichibackend.module.aftersale.service;

import com.zhichi.zhichibackend.common.auth.Identity;
import com.zhichi.zhichibackend.common.auth.ShopGuard;
import com.zhichi.zhichibackend.common.exception.BizException;
import com.zhichi.zhichibackend.module.aftersale.mapper.AftersaleMapper;
import com.zhichi.zhichibackend.module.aftersale.vo.AftersaleVO;
import com.zhichi.zhichibackend.module.media.mapper.MediaObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 售后写接口单测（W6-6，不含退款执行）。
 *
 * <p>用内存 mapper 覆盖判定分支：申请（归属 / 状态 / 金额 ≤ 实付 / 同一订单行仅一单未结案）、
 * 状态流转（非退款边白名单 / 买家不可自审 / 退款节点拒绝）、三视角列表与详情归属隔离。
 *
 * <p>资金红线刻意验证：{@code refunding}/{@code done} 等退款节点在服务层直接 409，
 * 且内存 mapper 的 {@code updateStatus} 复现 SQL 层白名单（即便服务层漏判也不写退款节点）。
 */
class AftersaleServiceTest {

    private static final long BUYER = 117L;
    private static final long SELLER = 101L;
    private static final long OTHER = 120L;
    private static final long SHOP = 1L;
    private static final long PRODUCT = 1001L;
    private static final String ORDER_NO = "ZC260101000002";

    private FakeAftersaleMapper mapper;
    private FakeMediaMapper media;
    private AftersaleService service;

    @BeforeEach
    void setUp() {
        mapper = new FakeAftersaleMapper();
        media = new FakeMediaMapper();
        service = new AftersaleService(mapper, media,
                identity(BUYER, false), shopGuard(0));
        mapper.order = order(ORDER_NO, "completed", BUYER, new BigDecimal("100.00"), BigDecimal.ZERO);
        mapper.items = List.of(item(501L, PRODUCT, SHOP, new BigDecimal("100.00"), 1));
        media.add("reviews/117/ev.jpg", BUYER);
    }

    /* ---------------- 申请：正常 ---------------- */

    @Test
    @DisplayName("① 正常申请：落 aftersale_request + 明细 + 流水，状态 pending")
    void createWritesAftersale() {
        Map<String, Object> body = body(ORDER_NO, "returnRefund", "质量问题（开裂 / 变形）",
                "收到就开裂了", new BigDecimal("100.00"), List.of("reviews/117/ev.jpg"));

        AftersaleVO vo = service.create(BUYER, body);

        assertThat(vo.getNo()).startsWith("AS");
        assertThat(vo.getStatus()).isEqualTo("pending");
        assertThat(vo.getOrderNo()).isEqualTo(ORDER_NO);
        assertThat(vo.getAmount()).isEqualByComparingTo("100.00");
        assertThat(vo.getImgs()).containsExactly("reviews/117/ev.jpg");
        assertThat(vo.getItems()).hasSize(1);
        assertThat(mapper.insertedRequest).hasSize(1);
        assertThat(mapper.insertedItems).hasSize(1);
        assertThat(mapper.logs).hasSize(1);
        assertThat(mapper.logs.get(0).getToStatus()).isEqualTo("pending");
    }

    @Test
    @DisplayName("② 仅退款 type=refundOnly 也能申请")
    void createRefundOnly() {
        Map<String, Object> body = body(ORDER_NO, "refundOnly", "不想要了", "",
                new BigDecimal("100.00"), null);
        AftersaleVO vo = service.create(BUYER, body);
        assertThat(vo.getType()).isEqualTo("refundOnly");
        assertThat(vo.getTypeText()).isEqualTo("仅退款");
    }

    /* ---------------- 申请：归属与状态 ---------------- */

    @Test
    @DisplayName("③ 他人订单 → 404（不确认存在性）")
    void createRejectsOtherBuyer() {
        AftersaleService otherSvc = new AftersaleService(mapper, media,
                identity(OTHER, false), shopGuard(0));
        assertThatThrownBy(() -> otherSvc.create(OTHER,
                body(ORDER_NO, "refundOnly", "x", "", new BigDecimal("1"), null)))
                .isInstanceOf(BizException.class)
                .extracting(e -> ((BizException) e).getErrorCode().code())
                .isEqualTo(40401);
    }

    @Test
    @DisplayName("④ 未支付订单 → 409（只有 paid/shipped/completed 可申请）")
    void createRejectsUnpaidOrder() {
        mapper.order = order(ORDER_NO, "unpaid", BUYER, BigDecimal.ZERO, BigDecimal.ZERO);
        assertThatThrownBy(() -> service.create(BUYER,
                body(ORDER_NO, "refundOnly", "x", "", new BigDecimal("1"), null)))
                .isInstanceOf(BizException.class)
                .extracting(e -> ((BizException) e).getErrorCode().code())
                .isEqualTo(40901);
    }

    @Test
    @DisplayName("⑤ 申请金额 > 实付可退 → 409")
    void createRejectsOverRefund() {
        mapper.order = order(ORDER_NO, "completed", BUYER, new BigDecimal("80.00"), BigDecimal.ZERO);
        assertThatThrownBy(() -> service.create(BUYER,
                body(ORDER_NO, "refundOnly", "x", "", new BigDecimal("100.00"), null)))
                .isInstanceOf(BizException.class)
                .extracting(e -> ((BizException) e).getErrorCode().code())
                .isEqualTo(40901);
    }

    @Test
    @DisplayName("⑥ 已有未结案售后 → 409")
    void createRejectsDuplicateOpen() {
        mapper.openItems.add(501L);
        assertThatThrownBy(() -> service.create(BUYER,
                body(ORDER_NO, "refundOnly", "x", "", new BigDecimal("1"), null)))
                .isInstanceOf(BizException.class)
                .extracting(e -> ((BizException) e).getErrorCode().code())
                .isEqualTo(40901);
    }

    /* ---------------- 申请：内容校验 ---------------- */

    @Test
    @DisplayName("⑦ type 非法 / 金额负 / 未知字段 → 400")
    void createValidatesInput() {
        Map<String, Object> badType = body(ORDER_NO, "free", "x", "", new BigDecimal("1"), null);
        assertThatThrownBy(() -> service.create(BUYER, badType)).isInstanceOf(BizException.class);

        Map<String, Object> negAmount = body(ORDER_NO, "refundOnly", "x", "", new BigDecimal("-1"), null);
        assertThatThrownBy(() -> service.create(BUYER, negAmount)).isInstanceOf(BizException.class);

        Map<String, Object> unknown = body(ORDER_NO, "refundOnly", "x", "", new BigDecimal("1"), null);
        unknown.put("status", "pending");
        assertThatThrownBy(() -> service.create(BUYER, unknown))
                .isInstanceOf(BizException.class)
                .extracting(e -> ((BizException) e).getErrorCode().code())
                .isEqualTo(40001);
    }

    @Test
    @DisplayName("⑧ 凭证非本人 → 400")
    void createRejectsOtherEvidence() {
        Map<String, Object> body = body(ORDER_NO, "refundOnly", "x", "", new BigDecimal("1"),
                List.of("reviews/120/other.jpg"));
        assertThatThrownBy(() -> service.create(BUYER, body))
                .isInstanceOf(BizException.class)
                .extracting(e -> ((BizException) e).getErrorCode().code())
                .isEqualTo(40001);
    }

    /* ---------------- 状态流转 ---------------- */

    private AftersaleVO createPending() {
        return service.create(BUYER,
                body(ORDER_NO, "returnRefund", "质量问题（开裂 / 变形）", "", new BigDecimal("50.00"), null));
    }

    @Test
    @DisplayName("⑨ 商家 agree → 200（核定金额写入 approved_amount）")
    void changeStatusAgreeBySeller() {
        AftersaleVO created = createPending();
        AftersaleService sellerSvc = new AftersaleService(mapper, media,
                identity(SELLER, false), shopGuard(SHOP));
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("to", "agreed");
        body.put("approved_amount", new BigDecimal("40.00"));

        AftersaleVO vo = sellerSvc.changeStatus(created.getNo(), body);
        assertThat(vo.getStatus()).isEqualTo("agreed");
        assertThat(vo.getApprovedAmount()).isEqualByComparingTo("40.00");
    }

    @Test
    @DisplayName("⑩ 买家自审 → 403（只有商家或平台可处理）")
    void changeStatusRejectsBuyer() {
        AftersaleVO created = createPending();
        assertThatThrownBy(() -> service.changeStatus(created.getNo(), Map.of("to", "agreed")))
                .isInstanceOf(BizException.class)
                .extracting(e -> ((BizException) e).getErrorCode().code())
                .isEqualTo(40301);
    }

    @Test
    @DisplayName("⑪ 退款节点 refunding/done/inspecting → 409（资金边界，硬阻塞）")
    void changeStatusRejectsRefundNodes() {
        AftersaleVO created = createPending();
        AftersaleService sellerSvc = new AftersaleService(mapper, media,
                identity(SELLER, false), shopGuard(SHOP));
        for (String to : List.of("refunding", "done", "inspecting", "closed")) {
            assertThatThrownBy(() -> sellerSvc.changeStatus(created.getNo(), Map.of("to", to)))
                    .isInstanceOf(BizException.class)
                    .extracting(e -> ((BizException) e).getErrorCode().code())
                    .isEqualTo(40901);
        }
    }

    @Test
    @DisplayName("⑫ 非本店商家 → 403")
    void changeStatusRejectsWrongSeller() {
        AftersaleVO created = createPending();
        // OTHER 是另一家店（SHOP=22）的 owner，不是本店成员
        AftersaleService wrongSeller = new AftersaleService(mapper, media,
                identity(OTHER, false), shopGuard(22L));
        assertThatThrownBy(() -> wrongSeller.changeStatus(created.getNo(), Map.of("to", "agreed")))
                .isInstanceOf(BizException.class)
                .extracting(e -> ((BizException) e).getErrorCode().code())
                .isEqualTo(40301);
    }

    @Test
    @DisplayName("⑬ 状态已变 / 源状态不符 → 409（谓词兜底）")
    void changeStatusConflict() {
        AftersaleVO created = createPending();
        AftersaleService sellerSvc = new AftersaleService(mapper, media,
                identity(SELLER, false), shopGuard(SHOP));
        sellerSvc.changeStatus(created.getNo(), Map.of("to", "rejected"));
        // 已 rejected 再 agree → 源状态不符
        assertThatThrownBy(() -> sellerSvc.changeStatus(created.getNo(), Map.of("to", "agreed")))
                .isInstanceOf(BizException.class)
                .extracting(e -> ((BizException) e).getErrorCode().code())
                .isEqualTo(40901);
    }

    /* ---------------- 详情与列表：归属隔离 ---------------- */

    @Test
    @DisplayName("⑭ 详情：买家/商家/平台可看，无关用户 404")
    void detailIsolation() {
        AftersaleVO created = createPending();

        assertThat(service.detail(created.getNo()).getNo()).isEqualTo(created.getNo());

        AftersaleService sellerSvc = new AftersaleService(mapper, media,
                identity(SELLER, false), shopGuard(SHOP));
        assertThat(sellerSvc.detail(created.getNo()).getNo()).isEqualTo(created.getNo());

        AftersaleService adminSvc = new AftersaleService(mapper, media,
                identity(999L, true), shopGuard(SHOP));
        assertThat(adminSvc.detail(created.getNo()).getNo()).isEqualTo(created.getNo());

        AftersaleService strangerSvc = new AftersaleService(mapper, media,
                identity(OTHER, false), shopGuard(22L));
        assertThatThrownBy(() -> strangerSvc.detail(created.getNo()))
                .isInstanceOf(BizException.class)
                .extracting(e -> ((BizException) e).getErrorCode().code())
                .isEqualTo(40401);
    }

    @Test
    @DisplayName("⑮ 列表：买家只看到自己的，商家只看到本店的")
    void listIsolation() {
        createPending();
        // 买家的列表：mapper.selectByBuyer 返回 buyer 的单
        List<AftersaleVO> buyerList = service.list(null);
        assertThat(buyerList).hasSize(1);

        // 商家的列表：selectByShop 按 shopIds 过滤
        AftersaleService sellerSvc = new AftersaleService(mapper, media,
                identity(SELLER, false), shopGuard(SHOP));
        List<AftersaleVO> sellerList = sellerSvc.list(null);
        assertThat(sellerList).hasSize(1);
    }

    /* ---------------- 夹具 ---------------- */

    private static Map<String, Object> body(String orderNo, String type, String reason,
                                            String desc, BigDecimal amount, List<String> imgs) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("order_no", orderNo);
        body.put("type", type);
        body.put("reason", reason);
        body.put("desc", desc);
        body.put("amount", amount);
        if (imgs != null) {
            body.put("imgs", imgs);
        }
        return body;
    }

    private static AftersaleMapper.OrderRow order(String orderNo, String status, long buyer,
                                                  BigDecimal paid, BigDecimal refunded) {
        AftersaleMapper.OrderRow row = new AftersaleMapper.OrderRow();
        row.setId(1L);
        row.setOrderNo(orderNo);
        row.setStatus(status);
        row.setBuyerUserId(buyer);
        row.setPaidAmount(paid);
        row.setRefundedAmount(refunded);
        row.setPayableAmount(paid);
        return row;
    }

    private static AftersaleMapper.ItemRow item(long id, long productId, long shopId,
                                                BigDecimal lineAmount, int quantity) {
        AftersaleMapper.ItemRow row = new AftersaleMapper.ItemRow();
        row.setId(id);
        row.setShopOrderId(2L);
        row.setProductId(productId);
        row.setShopId(shopId);
        row.setTitle("青花盖碗");
        row.setUnitPrice(lineAmount);
        row.setQuantity(quantity);
        row.setLineAmount(lineAmount);
        return row;
    }

    private static Identity identity(long userId, boolean admin) {
        return new Identity() {
            @Override
            public long id() {
                return userId;
            }

            @Override
            public String userNo() {
                return "U" + userId;
            }

            @Override
            public List<String> roles() {
                return admin ? List.of("admin") : List.of("customer");
            }

            @Override
            public boolean hasRole(String role) {
                return admin && "admin".equals(role);
            }

            @Override
            public String jti() {
                return "jti-" + userId;
            }
        };
    }

    private static ShopGuard shopGuard(long shopId) {
        // 单测用极简 ShopGuard 桩：myShopIds 返回 {shopId}（表示该用户是这家店的成员）
        return new ShopGuard(null, null) {
            @Override
            public Set<Long> myShopIds() {
                return shopId <= 0 ? Set.of() : Set.of(shopId);
            }

            @Override
            public void requireMember(long sid) {
                // 未使用
            }
        };
    }

    /* ---------------- 内存 mapper ---------------- */

    static class FakeAftersaleMapper implements AftersaleMapper {

        AftersaleMapper.OrderRow order;
        List<AftersaleMapper.ItemRow> items = List.of();
        final Set<Long> openItems = new LinkedHashSet<>();
        final List<RequestRow> insertedRequest = new ArrayList<>();
        final List<ItemLineRow> insertedItems = new ArrayList<>();
        final List<EvidenceRow> insertedEvidence = new ArrayList<>();
        final List<StatusLogRow> logs = new ArrayList<>();
        final Map<Long, RequestRow> requests = new LinkedHashMap<>();
        private long seq = 1;

        @Override
        public OrderRow selectOrderForAftersale(String orderNo) {
            return order;
        }

        @Override
        public List<ItemRow> selectOrderItems(long orderId) {
            return items;
        }

        @Override
        public int countOpenAftersaleByItem(long orderItemId) {
            return openItems.contains(orderItemId) ? 1 : 0;
        }

        @Override
        public int insertAftersale(RequestRow row) {
            row.setId(seq++);
            // 模拟生产 SQL 的 JOIN 回填：orderNo 来自 order、shopId 来自第一条订单行所属店铺
            row.setOrderNo(order != null ? order.getOrderNo() : null);
            if (!items.isEmpty()) {
                row.setShopId(items.get(0).getShopId());
                row.setShopName("青瓷小铺");
            }
            insertedRequest.add(row);
            requests.put(row.getId(), row);
            return 1;
        }

        @Override
        public int insertAftersaleItem(ItemLineRow row) {
            row.setId((long) (insertedItems.size() + 1));
            insertedItems.add(row);
            return 1;
        }

        @Override
        public int insertAftersaleEvidence(EvidenceRow row) {
            row.setId((long) (insertedEvidence.size() + 1));
            insertedEvidence.add(row);
            return 1;
        }

        @Override
        public RequestRow selectByNo(String no) {
            return requests.values().stream()
                    .filter(r -> no.equals(r.getAftersaleNo()))
                    .findFirst().orElse(null);
        }

        @Override
        public RequestRow selectByNoForUpdate(String no) {
            return selectByNo(no);
        }

        @Override
        public List<RequestRow> selectByBuyer(long buyerId) {
            return requests.values().stream()
                    .filter(r -> r.getApplicantUserId() != null && r.getApplicantUserId() == buyerId)
                    .toList();
        }

        @Override
        public List<RequestRow> selectByShop(List<Long> shopIds) {
            return requests.values().stream()
                    .filter(r -> r.getShopId() != null && shopIds.contains(r.getShopId()))
                    .toList();
        }

        @Override
        public List<RequestRow> selectAll() {
            return new ArrayList<>(requests.values());
        }

        @Override
        public List<ItemLineRow> selectItems(long aftersaleId) {
            return insertedItems.stream()
                    .filter(r -> r.getAftersaleId() == aftersaleId)
                    .toList();
        }

        @Override
        public List<EvidenceRow> selectEvidence(long aftersaleId) {
            return insertedEvidence.stream()
                    .filter(r -> r.getAftersaleId() == aftersaleId)
                    .toList();
        }

        @Override
        public List<StatusLogRow> selectStatusLogs(long aftersaleId) {
            return logs.stream().filter(l -> l.getAftersaleId() == aftersaleId).toList();
        }

        @Override
        public int updateStatus(long id, String fromStatus, String toStatus,
                                BigDecimal approvedAmount, LocalDateTime resolvedAt) {
            RequestRow row = requests.get(id);
            if (row == null || !fromStatus.equals(row.getStatus())) {
                return 0;
            }
            // SQL 层白名单复现：只允许 pending→agreed/rejected、agreed→rejected
            boolean allowed = ("pending".equals(fromStatus) && ("agreed".equals(toStatus) || "rejected".equals(toStatus)))
                    || ("agreed".equals(fromStatus) && "rejected".equals(toStatus));
            if (!allowed) {
                return 0;
            }
            row.setStatus(toStatus);
            if ("agreed".equals(toStatus)) {
                row.setApprovedAmount(approvedAmount);
            }
            if ("rejected".equals(toStatus)) {
                row.setResolvedAt(resolvedAt);
            }
            return 1;
        }

        @Override
        public int insertStatusLog(StatusLogRow row) {
            row.setId((long) (logs.size() + 1));
            row.setCreatedAt(LocalDateTime.now());
            logs.add(row);
            return 1;
        }
    }

    static class FakeMediaMapper implements MediaObjectMapper {

        final Map<String, MediaObjectRow> rows = new LinkedHashMap<>();

        void add(String key, long owner) {
            MediaObjectRow row = new MediaObjectRow();
            row.setObjectKey(key);
            row.setOwnerUserId(owner);
            row.setScope("aftersale");
            rows.put(key, row);
        }

        @Override
        public int insert(MediaObjectRow row) {
            return 1;
        }

        @Override
        public MediaObjectRow selectByKey(String objectKey) {
            return rows.get(objectKey);
        }

        @Override
        public List<MediaObjectRow> selectByKeys(Collection<String> keys) {
            List<MediaObjectRow> out = new ArrayList<>();
            for (String key : keys) {
                if (rows.containsKey(key)) {
                    out.add(rows.get(key));
                }
            }
            return out;
        }

        @Override
        public int softDelete(long id, LocalDateTime at) {
            return 1;
        }
    }
}
