package com.zhichi.zhichibackend.module.order.service;

import com.zhichi.zhichibackend.support.TestMediaResolver;

import com.zhichi.zhichibackend.common.exception.BizException;
import com.zhichi.zhichibackend.common.exception.ErrorCode;
import com.zhichi.zhichibackend.module.order.vo.OrderVO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static com.zhichi.zhichibackend.module.order.service.OrderTestSupport.ADDRESS_ID;
import static com.zhichi.zhichibackend.module.order.service.OrderTestSupport.BUYER;
import static com.zhichi.zhichibackend.module.order.service.OrderTestSupport.COUPON_ID;
import static com.zhichi.zhichibackend.module.order.service.OrderTestSupport.OTHER;
import static com.zhichi.zhichibackend.module.order.service.OrderTestSupport.PRODUCT_A;
import static com.zhichi.zhichibackend.module.order.service.OrderTestSupport.PRODUCT_B;
import static com.zhichi.zhichibackend.module.order.service.OrderTestSupport.SHOP_A;
import static com.zhichi.zhichibackend.module.order.service.OrderTestSupport.SHOP_B;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 下单 / 状态机 / 改单 的业务规则（W6-4）。
 *
 * <p>覆盖"钱与状态"的每一处判断：服务端计价、库存条件扣减、券同事务核销与回退、
 * 幂等（预查 + 唯一键仲裁）、状态机四条负向（to=paid / 买家发货 / 源状态不符 / 未知目标）、
 * 惰性超时关单、改单白名单。行锁语义无法在内存复现，并发由隔离验收脚本承担。
 */
class OrderServiceTest {

    private OrderTestSupport.FakeOrderMapper mapper;
    private OrderService service;

    @BeforeEach
    void setUp() {
        mapper = new OrderTestSupport.FakeOrderMapper();
        service = new OrderService(mapper, OrderTestSupport.properties(Duration.ofMinutes(30)),
                OrderTestSupport.phoneCipher(), OrderTestSupport.objectMapper(),
                new OrderExpiryService(mapper), TestMediaResolver.create());
    }

    /* ============================================================ 下单 */

    @Test
    @DisplayName("下单成功：金额按库价计算、初始 unpaid、pay_expire 已设、明细与快照齐备")
    void createSuccess() {
        OrderVO vo = service.create(BUYER, OrderTestSupport.createBody("req-1", PRODUCT_A, 2));

        assertThat(vo.getStatus()).isEqualTo("unpaid");
        assertThat(vo.getGoodsAmount()).isEqualByComparingTo("200.00");
        assertThat(vo.getPayableAmount()).isEqualByComparingTo("200.00");
        assertThat(vo.getPaidAmount()).isEqualByComparingTo("0.00");
        assertThat(vo.getPaidAt()).isNull();
        assertThat(vo.getPayExpireAt()).isAfter(LocalDateTime.now());
        assertThat(vo.getItemCount()).isEqualTo(2);
        assertThat(vo.getShops()).hasSize(1);
        assertThat(vo.getShops().get(0).getStatus()).isEqualTo("unpaid");
        assertThat(vo.getItems()).hasSize(1);
        assertThat(vo.getItems().get(0).getTitle()).isEqualTo("青花盖碗");
        assertThat(vo.getItems().get(0).getUnitPrice()).isEqualByComparingTo("100.00");
        assertThat(vo.getLogs()).hasSize(1);
        assertThat(vo.getLogs().get(0).getToStatus()).isEqualTo("unpaid");
        // 库存已扣
        assertThat(mapper.products.get(PRODUCT_A).getInventory()).isEqualTo(3);
    }

    @Test
    @DisplayName("多店订单：按店铺拆子单，优惠按金额占比分摊且合计等于总优惠")
    void createSplitsByShop() {
        Map<String, Object> body = new HashMap<>();
        body.put("client_request_id", "req-split");
        body.put("items", List.of(
                Map.of("product_id", PRODUCT_A, "quantity", 1),
                Map.of("product_id", PRODUCT_B, "quantity", 2)));
        body.put("address_id", ADDRESS_ID);
        body.put("coupon_id", COUPON_ID);

        OrderVO vo = service.create(BUYER, body);

        assertThat(vo.getShops()).hasSize(2);
        assertThat(vo.getShops()).extracting(s -> s.getShopId())
                .containsExactlyInAnyOrder(String.valueOf(SHOP_A), String.valueOf(SHOP_B));
        assertThat(vo.getGoodsAmount()).isEqualByComparingTo("201.00");
        assertThat(vo.getCouponDiscountAmount()).isEqualByComparingTo("20.00");
        assertThat(vo.getPayableAmount()).isEqualByComparingTo("181.00");
        BigDecimal allocated = vo.getShops().stream()
                .map(s -> s.getDiscountAmount()).reduce(BigDecimal.ZERO, BigDecimal::add);
        assertThat(allocated).isEqualByComparingTo("20.00");
        assertThat(mapper.coupons.get(COUPON_ID).getStatus()).isEqualTo("used");
    }

    @Test
    @DisplayName("幂等：同 client_request_id 第二次下单返回原单，不产生第二单、不重复扣库存")
    void createIsIdempotent() {
        OrderVO first = service.create(BUYER, OrderTestSupport.createBody("req-2", PRODUCT_A, 1));
        int stockAfterFirst = mapper.products.get(PRODUCT_A).getInventory();

        OrderVO second = service.create(BUYER, OrderTestSupport.createBody("req-2", PRODUCT_A, 1));

        assertThat(second.getOrderNo()).isEqualTo(first.getOrderNo());
        assertThat(mapper.orders).hasSize(1);
        assertThat(mapper.products.get(PRODUCT_A).getInventory()).isEqualTo(stockAfterFirst);
    }

    @Test
    @DisplayName("幂等：唯一键仲裁命中（并发同键）也返回原单")
    void createIdempotentOnUniqueKeyRace() {
        OrderVO first = service.create(BUYER, OrderTestSupport.createBody("req-3", PRODUCT_A, 1));
        // 模拟"预查没命中、插入时撞唯一键"：下一次插入直接抛 DuplicateKeyException
        mapper.throwDuplicateOnInsert = true;

        OrderVO second = service.create(BUYER, OrderTestSupport.createBody("req-3", PRODUCT_A, 1));
        assertThat(second.getOrderNo()).isEqualTo(first.getOrderNo());
        assertThat(mapper.orders).hasSize(1);
    }

    @Test
    @DisplayName("参数：缺 client_request_id / 带 status / 带金额字段 / 空 items → 400")
    void createRejectsBadBody() {
        Map<String, Object> noKey = OrderTestSupport.createBody("x", PRODUCT_A, 1);
        noKey.remove("client_request_id");
        assertInvalid(noKey, "缺少 client_request_id");

        Map<String, Object> withStatus = OrderTestSupport.createBody("req-4", PRODUCT_A, 1);
        withStatus.put("status", "paid");
        assertInvalid(withStatus, "status");

        Map<String, Object> withPrice = OrderTestSupport.createBody("req-5", PRODUCT_A, 1);
        withPrice.put("payable_amount", 1);
        assertInvalid(withPrice, "不支持的字段");

        Map<String, Object> emptyItems = new HashMap<>();
        emptyItems.put("client_request_id", "req-6");
        emptyItems.put("items", List.of());
        emptyItems.put("address_id", ADDRESS_ID);
        assertInvalid(emptyItems, "items 不能为空");
    }

    @Test
    @DisplayName("商品不可购买：已下架 409、不存在 404、店铺停用 404、库存不足 409")
    void createRejectsUnpurchasable() {
        mapper.products.get(PRODUCT_A).setStatus("off_shelf");
        assertConflict(OrderTestSupport.createBody("req-7", PRODUCT_A, 1), "已下架");
        mapper.products.get(PRODUCT_A).setStatus("on_sale");

        assertNotFound(OrderTestSupport.createBody("req-8", 999999L, 1), "作品");

        mapper.products.get(PRODUCT_A).setShopStatus("suspended");
        assertNotFound(OrderTestSupport.createBody("req-9", PRODUCT_A, 1), "店铺");
        mapper.products.get(PRODUCT_A).setShopStatus("active");

        assertConflict(OrderTestSupport.createBody("req-10", PRODUCT_A, 99), "库存不足");
    }

    @Test
    @DisplayName("库存并发：预检通过但条件扣减失败（被抢完）→ 409")
    void createRejectsWhenStockTakenConcurrently() {
        // 预检看到 5 件，插入后扣减前把库存改成 0（模拟另一个事务抢先）
        OrderTestSupport.FakeOrderMapper racing = new OrderTestSupport.FakeOrderMapper() {
            @Override
            public int decrementStock(long productId, int quantity) {
                return 0;
            }
        };
        OrderService racingService = new OrderService(racing,
                OrderTestSupport.properties(Duration.ofMinutes(30)),
                OrderTestSupport.phoneCipher(), OrderTestSupport.objectMapper(),
                new OrderExpiryService(racing), TestMediaResolver.create());

        assertThatThrownBy(() -> racingService.create(BUYER,
                OrderTestSupport.createBody("req-11", PRODUCT_A, 1)))
                .isInstanceOf(BizException.class)
                .extracting(e -> ((BizException) e).getErrorCode())
                .isEqualTo(ErrorCode.CONFLICT);
    }

    @Test
    @DisplayName("券：他人券 404 / 已用 409 / 门槛不足 409 / 店铺不接受 409")
    void createRejectsBadCoupon() {
        Map<String, Object> otherCoupon = OrderTestSupport.createBody("req-12", PRODUCT_A, 1);
        otherCoupon.put("coupon_id", 999999L);
        assertNotFound(otherCoupon, "优惠券");

        mapper.coupons.get(COUPON_ID).setStatus("used");
        Map<String, Object> usedCoupon = OrderTestSupport.createBody("req-13", PRODUCT_A, 1);
        usedCoupon.put("coupon_id", COUPON_ID);
        assertConflict(usedCoupon, "已使用");

        mapper.coupons.get(COUPON_ID).setStatus("unused");
        Map<String, Object> smallOrder = OrderTestSupport.createBody("req-14", PRODUCT_B, 1);
        smallOrder.put("coupon_id", COUPON_ID);
        assertConflict(smallOrder, "门槛");

        mapper.rejectedPolicies.add(SHOP_A + ":7001");
        Map<String, Object> rejected = OrderTestSupport.createBody("req-15", PRODUCT_A, 1);
        rejected.put("coupon_id", COUPON_ID);
        assertConflict(rejected, "不接受");
    }

    /* ============================================================ 状态机 */

    @Test
    @DisplayName("状态机：买家取消 unpaid → cancelled，库存回补、券回退、流水 actor=buyer")
    void buyerCancelsUnpaid() {
        OrderVO created = service.create(BUYER, OrderTestSupport.createBody("req-20", PRODUCT_A, 1));
        mapper.coupons.get(COUPON_ID).setStatus("used");

        OrderVO cancelled = service.changeStatus(BUYER, false, created.getOrderNo(),
                Map.of("to", "cancelled", "note", "不想要了"));

        assertThat(cancelled.getStatus()).isEqualTo("cancelled");
        assertThat(cancelled.getCancelledAt()).isNotNull();
        assertThat(mapper.products.get(PRODUCT_A).getInventory()).isEqualTo(5);
        assertThat(mapper.coupons.get(COUPON_ID).getStatus()).isEqualTo("unused");
        assertThat(cancelled.getLogs()).extracting("toStatus").contains("cancelled");
        assertThat(cancelled.getLogs().get(1).getActorType()).isEqualTo("buyer");

        // 二次取消：源状态已不是 unpaid → 409
        assertConflictStatus(created.getOrderNo(), BUYER, "cancelled");
    }

    @Test
    @DisplayName("状态机：to=paid 一律 409（买家与管理员都是），F-06")
    void paidIsForbiddenOverHttp() {
        OrderVO created = service.create(BUYER, OrderTestSupport.createBody("req-21", PRODUCT_A, 1));

        assertConflictStatus(created.getOrderNo(), BUYER, "paid");
        assertConflictStatus(created.getOrderNo(), 999L, "paid");
        assertThat(mapper.orders.get(1L).getStatus()).isEqualTo("unpaid");
    }

    @Test
    @DisplayName("状态机：买家不能发货（403），非成员也不能发货（403）")
    void onlySellerShips() {
        OrderVO created = service.create(BUYER, OrderTestSupport.createBody("req-22", PRODUCT_A, 1));
        mapper.orders.get(1L).setStatus("paid");

        assertForbidden(created.getOrderNo(), BUYER, "shipped");
        assertForbidden(created.getOrderNo(), OTHER, "shipped");
    }

    @Test
    @DisplayName("状态机：卖家发货（paid→shipped）→ 买家确认（shipped→completed）")
    void sellerShipsThenBuyerCompletes() {
        OrderVO created = service.create(BUYER, OrderTestSupport.createBody("req-23", PRODUCT_A, 1));
        mapper.orders.get(1L).setStatus("paid");
        mapper.orderMembers.put(1L, Set.of(301L));

        OrderVO shipped = service.changeStatus(301L, false, created.getOrderNo(), Map.of("to", "shipped"));
        assertThat(shipped.getStatus()).isEqualTo("shipped");
        assertThat(shipped.getShops().get(0).getStatus()).isEqualTo("shipped");
        assertThat(shipped.getLogs().get(shipped.getLogs().size() - 1).getActorType()).isEqualTo("seller");

        OrderVO completed = service.changeStatus(BUYER, false, created.getOrderNo(), Map.of("to", "completed"));
        assertThat(completed.getStatus()).isEqualTo("completed");
        assertThat(completed.getCompletedAt()).isNotNull();
    }

    @Test
    @DisplayName("状态机：源状态不符 → 409；未知目标 → 400；兼容字段 status → 400")
    void stateMachineNegatives() {
        OrderVO created = service.create(BUYER, OrderTestSupport.createBody("req-24", PRODUCT_A, 1));

        // unpaid 直接 completed：源状态不符
        assertConflictStatus(created.getOrderNo(), BUYER, "completed");

        assertThatThrownBy(() -> service.changeStatus(BUYER, false, created.getOrderNo(),
                Map.of("to", "done")))
                .isInstanceOf(BizException.class)
                .extracting(e -> ((BizException) e).getErrorCode())
                .isEqualTo(ErrorCode.INVALID_PARAM);

        assertThatThrownBy(() -> service.changeStatus(BUYER, false, created.getOrderNo(),
                Map.of("status", "cancelled")))
                .isInstanceOf(BizException.class)
                .extracting(e -> ((BizException) e).getErrorCode())
                .isEqualTo(ErrorCode.INVALID_PARAM);
    }

    @Test
    @DisplayName("超时关单：过期 unpaid 在下一次状态操作时被 system 关闭，之后取消请求 409")
    void expiredOrderIsClosedLazily() {
        OrderService shortLived = new OrderService(mapper,
                OrderTestSupport.properties(Duration.ofMillis(1)),
                OrderTestSupport.phoneCipher(), OrderTestSupport.objectMapper(),
                new OrderExpiryService(mapper), TestMediaResolver.create());
        OrderVO created = shortLived.create(BUYER, OrderTestSupport.createBody("req-25", PRODUCT_A, 1));
        String orderNo = created.getOrderNo();

        // 立刻过期
        mapper.orders.get(1L).setPayExpireAt(LocalDateTime.now().minusSeconds(1));

        assertConflictStatus(orderNo, BUYER, "cancelled");

        assertThat(mapper.orders.get(1L).getStatus()).isEqualTo("cancelled");
        assertThat(mapper.products.get(PRODUCT_A).getInventory()).isEqualTo(5);
        assertThat(mapper.logs).anyMatch(l -> "system".equals(l.getActorType())
                && "cancelled".equals(l.getToStatus()));
    }

    /* ============================================================ 改单 */

    @Test
    @DisplayName("改单：仅本人、仅 unpaid；可改备注与收货快照")
    void patchRules() {
        OrderVO created = service.create(BUYER, OrderTestSupport.createBody("req-30", PRODUCT_A, 1));

        OrderVO patched = service.patch(BUYER, created.getOrderNo(), Map.of(
                "buyer_note", "请用礼盒", "receiver_detail", "陶溪川 2 号"));
        assertThat(patched.getBuyerNote()).isEqualTo("请用礼盒");
        assertThat(patched.getReceiverDetail()).isEqualTo("陶溪川 2 号");

        assertThatThrownBy(() -> service.patch(OTHER, created.getOrderNo(),
                Map.of("buyer_note", "x")))
                .isInstanceOf(BizException.class)
                .extracting(e -> ((BizException) e).getErrorCode())
                .isEqualTo(ErrorCode.NOT_FOUND);

        assertThatThrownBy(() -> service.patch(BUYER, created.getOrderNo(),
                Map.of("status", "paid")))
                .isInstanceOf(BizException.class)
                .extracting(e -> ((BizException) e).getErrorCode())
                .isEqualTo(ErrorCode.INVALID_PARAM);

        mapper.orders.get(1L).setStatus("paid");
        assertThatThrownBy(() -> service.patch(BUYER, created.getOrderNo(),
                Map.of("buyer_note", "x")))
                .isInstanceOf(BizException.class)
                .extracting(e -> ((BizException) e).getErrorCode())
                .isEqualTo(ErrorCode.CONFLICT);
    }

    @Test
    @DisplayName("改单：手机号重新加密（不回写明文），非法手机号 400")
    void patchPhoneIsEncrypted() {
        OrderVO created = service.create(BUYER, OrderTestSupport.createBody("req-31", PRODUCT_A, 1));
        service.patch(BUYER, created.getOrderNo(), Map.of("receiver_phone", "13800000009"));
        byte[] stored = mapper.orders.get(1L).getReceiverPhone();
        assertThat(stored).isNotNull();
        assertThat(new String(stored)).doesNotContain("13800000009");

        assertThatThrownBy(() -> service.patch(BUYER, created.getOrderNo(),
                Map.of("receiver_phone", "123")))
                .isInstanceOf(BizException.class)
                .extracting(e -> ((BizException) e).getErrorCode())
                .isEqualTo(ErrorCode.INVALID_PARAM);
    }

    /* ============================================================ 辅助 */

    private void assertInvalid(Map<String, Object> body, String messagePart) {
        assertThatThrownBy(() -> service.create(BUYER, body))
                .as("预期因「%s」被拒", messagePart)
                .isInstanceOf(BizException.class)
                .hasMessageContaining(messagePart)
                .extracting(e -> ((BizException) e).getErrorCode())
                .isEqualTo(ErrorCode.INVALID_PARAM);
    }

    private void assertConflict(Map<String, Object> body, String messagePart) {
        assertThatThrownBy(() -> service.create(BUYER, body))
                .as("预期因「%s」被拒", messagePart)
                .isInstanceOf(BizException.class)
                .hasMessageContaining(messagePart)
                .extracting(e -> ((BizException) e).getErrorCode())
                .isEqualTo(ErrorCode.CONFLICT);
    }

    private void assertNotFound(Map<String, Object> body, String messagePart) {
        assertThatThrownBy(() -> service.create(BUYER, body))
                .as("预期因「%s」被拒", messagePart)
                .isInstanceOf(BizException.class)
                .hasMessageContaining(messagePart)
                .extracting(e -> ((BizException) e).getErrorCode())
                .isEqualTo(ErrorCode.NOT_FOUND);
    }

    private void assertConflictStatus(String orderNo, long actor, String to) {
        assertThatThrownBy(() -> service.changeStatus(actor, false, orderNo, Map.of("to", to)))
                .isInstanceOf(BizException.class)
                .extracting(e -> ((BizException) e).getErrorCode())
                .isEqualTo(ErrorCode.CONFLICT);
    }

    private void assertForbidden(String orderNo, long actor, String to) {
        assertThatThrownBy(() -> service.changeStatus(actor, false, orderNo, Map.of("to", to)))
                .isInstanceOf(BizException.class)
                .extracting(e -> ((BizException) e).getErrorCode())
                .isEqualTo(ErrorCode.FORBIDDEN);
    }
}
