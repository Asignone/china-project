package com.zhichi.zhichibackend.module.payment.service;

import com.zhichi.zhichibackend.support.TestMediaResolver;

import com.zhichi.zhichibackend.common.exception.BizException;
import com.zhichi.zhichibackend.common.exception.ErrorCode;
import com.zhichi.zhichibackend.config.PaymentProperties;
import com.zhichi.zhichibackend.module.order.service.OrderExpiryService;
import com.zhichi.zhichibackend.module.order.service.OrderService;
import com.zhichi.zhichibackend.module.order.service.OrderTestSupport;
import com.zhichi.zhichibackend.module.order.vo.OrderVO;
import com.zhichi.zhichibackend.module.payment.provider.MockPaymentProvider;
import com.zhichi.zhichibackend.module.payment.provider.UnavailablePaymentProvider;
import com.zhichi.zhichibackend.module.payment.vo.PaymentResultVO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.LocalDateTime;

import static com.zhichi.zhichibackend.module.order.service.OrderTestSupport.BUYER;
import static com.zhichi.zhichibackend.module.order.service.OrderTestSupport.OTHER;
import static com.zhichi.zhichibackend.module.order.service.OrderTestSupport.PRODUCT_A;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Mock 支付规则（W6-4）。
 *
 * <p>覆盖四件必须成立的事：
 * <ol>
 *   <li>支付成功后订单 {@code unpaid→paid}、{@code paid_at}/{@code paid_amount} 有值、子单同步；</li>
 *   <li>重复调用返回 {@code idempotent=true}，<b>不产生第二条成功交易</b>（唯一键 + 状态双保险）；</li>
 *   <li>非本人 404、非 unpaid 409、已过期 409（并触发惰性关单）；</li>
 *   <li>通道不可用时 {@code 503/50204}，且<b>不产生任何写入</b>（不伪造支付成功）。</li>
 * </ol>
 */
class PaymentServiceTest {

    private OrderTestSupport.FakeOrderMapper orderMapper;
    private OrderTestSupport.FakePaymentMapper paymentMapper;
    private OrderService orderService;
    private OrderExpiryService expiryService;
    private PaymentService service;

    @BeforeEach
    void setUp() {
        orderMapper = new OrderTestSupport.FakeOrderMapper();
        paymentMapper = new OrderTestSupport.FakePaymentMapper();
        expiryService = new OrderExpiryService(orderMapper);
        orderService = new OrderService(orderMapper,
                OrderTestSupport.properties(Duration.ofMinutes(30)),
                OrderTestSupport.phoneCipher(), OrderTestSupport.objectMapper(), expiryService,
                TestMediaResolver.create());
        PaymentProperties props = new PaymentProperties();
        props.setMockEnabled(true);
        service = new PaymentService(new MockPaymentProvider(props), paymentMapper, orderMapper, expiryService);
    }

    @Test
    @DisplayName("Mock 支付成功：订单转 paid、写一条成功交易、子单同步、流水 actor=system")
    void mockPaySucceeds() {
        OrderVO order = orderService.create(BUYER, OrderTestSupport.createBody("pay-1", PRODUCT_A, 1));

        PaymentResultVO result = service.mockPay(BUYER, order.getOrderNo());

        assertThat(result.getStatus()).isEqualTo("paid");
        assertThat(result.isMock()).isTrue();
        assertThat(result.isIdempotent()).isFalse();
        assertThat(result.getAmount()).isEqualByComparingTo("100.00");
        assertThat(result.getPaidAt()).isNotNull();

        assertThat(orderMapper.orders.get(1L).getStatus()).isEqualTo("paid");
        assertThat(orderMapper.orders.get(1L).getPaidAt()).isNotNull();
        assertThat(orderMapper.orders.get(1L).getPaidAmount()).isEqualByComparingTo("100.00");
        assertThat(orderMapper.shopOrders.get(0).getStatus()).isEqualTo("paid");
        assertThat(paymentMapper.rows).hasSize(1);
        assertThat(paymentMapper.rows.get(0).getStatus()).isEqualTo("success");
        assertThat(paymentMapper.rows.get(0).getProvider()).isEqualTo("mock");
        assertThat(orderMapper.logs).anyMatch(l -> "paid".equals(l.getToStatus())
                && "system".equals(l.getActorType()));
    }

    @Test
    @DisplayName("重复调用：幂等返回，不产生第二条成功交易，金额与时间不变")
    void mockPayIsIdempotent() {
        OrderVO order = orderService.create(BUYER, OrderTestSupport.createBody("pay-2", PRODUCT_A, 1));
        PaymentResultVO first = service.mockPay(BUYER, order.getOrderNo());

        PaymentResultVO second = service.mockPay(BUYER, order.getOrderNo());

        assertThat(second.isIdempotent()).isTrue();
        assertThat(second.getRequestId()).isEqualTo(first.getRequestId());
        assertThat(second.getPaidAt()).isEqualTo(first.getPaidAt());
        assertThat(paymentMapper.rows).hasSize(1);
    }

    @Test
    @DisplayName("并发重复确认（插入撞唯一键）：回读已成功交易，仍只一条记录")
    void mockPayHandlesUniqueKeyRace() {
        OrderVO order = orderService.create(BUYER, OrderTestSupport.createBody("pay-3", PRODUCT_A, 1));
        paymentMapper.throwDuplicateOnInsert = false;
        service.mockPay(BUYER, order.getOrderNo());

        // 第二次：强行让插入撞唯一键（模拟并发读到同一份"未支付"快照）
        orderMapper.orders.get(1L).setStatus("unpaid");
        paymentMapper.throwDuplicateOnInsert = true;
        PaymentResultVO result = service.mockPay(BUYER, order.getOrderNo());

        assertThat(result.isIdempotent()).isTrue();
        assertThat(paymentMapper.rows).hasSize(1);
    }

    @Test
    @DisplayName("非本人 404；非 unpaid 409；订单不存在 404")
    void mockPayRejections() {
        OrderVO order = orderService.create(BUYER, OrderTestSupport.createBody("pay-4", PRODUCT_A, 1));

        assertNotFound(() -> service.mockPay(OTHER, order.getOrderNo()), "订单");
        assertNotFound(() -> service.mockPay(BUYER, "ZC-NOT-EXIST"), "订单");

        orderMapper.orders.get(1L).setStatus("cancelled");
        assertConflict(() -> service.mockPay(BUYER, order.getOrderNo()), "不可支付");
        assertThat(paymentMapper.rows).isEmpty();
    }

    @Test
    @DisplayName("过期订单：先惰性关单再拒绝支付（409），库存回补")
    void mockPayOnExpiredOrderClosesIt() {
        OrderVO order = orderService.create(BUYER, OrderTestSupport.createBody("pay-5", PRODUCT_A, 1));
        orderMapper.orders.get(1L).setPayExpireAt(LocalDateTime.now().minusSeconds(1));

        assertConflict(() -> service.mockPay(BUYER, order.getOrderNo()), "超时");

        assertThat(orderMapper.orders.get(1L).getStatus()).isEqualTo("cancelled");
        assertThat(orderMapper.products.get(PRODUCT_A).getInventory()).isEqualTo(5);
        assertThat(paymentMapper.rows).isEmpty();
    }

    @Test
    @DisplayName("通道不可用：503/50204，且不产生任何写入（不伪造支付成功）")
    void unavailableProviderFailsClosed() {
        PaymentService failing = new PaymentService(
                new UnavailablePaymentProvider("真实支付未接入"), paymentMapper, orderMapper, expiryService);
        OrderVO order = orderService.create(BUYER, OrderTestSupport.createBody("pay-6", PRODUCT_A, 1));

        assertThatThrownBy(() -> failing.mockPay(BUYER, order.getOrderNo()))
                .isInstanceOf(BizException.class)
                .extracting(e -> ((BizException) e).getErrorCode())
                .isEqualTo(ErrorCode.PAYMENT_PROVIDER_UNAVAILABLE);

        assertThat(orderMapper.orders.get(1L).getStatus()).isEqualTo("unpaid");
        assertThat(paymentMapper.rows).isEmpty();
    }

    private void assertNotFound(Runnable action, String messagePart) {
        assertThatThrownBy(action::run)
                .isInstanceOf(BizException.class)
                .hasMessageContaining(messagePart)
                .extracting(e -> ((BizException) e).getErrorCode())
                .isEqualTo(ErrorCode.NOT_FOUND);
    }

    private void assertConflict(Runnable action, String messagePart) {
        assertThatThrownBy(action::run)
                .isInstanceOf(BizException.class)
                .hasMessageContaining(messagePart)
                .extracting(e -> ((BizException) e).getErrorCode())
                .isEqualTo(ErrorCode.CONFLICT);
    }
}
