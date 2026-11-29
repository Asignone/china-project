package com.zhichi.zhichibackend.module.order.service;

import com.zhichi.zhichibackend.common.exception.BizException;
import com.zhichi.zhichibackend.common.exception.ErrorCode;
import com.zhichi.zhichibackend.module.order.mapper.OrderMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 计价规则（W6-4，纯函数）。
 *
 * <p>覆盖三类券的减免、门槛拒绝、折扣封顶、金额下限与子单分摊尾差：
 * 这些是"用户看到的实付金额"的唯一来源，算错就是资金差错。
 */
class OrderPricingTest {

    private static final LocalDateTime NOW = LocalDateTime.of(2026, 11, 16, 12, 0);

    private static OrderMapper.CouponTemplateRow template(String type, String threshold,
                                                          String value, String unit, String cap) {
        OrderMapper.CouponTemplateRow row = new OrderMapper.CouponTemplateRow();
        row.setId(1L);
        row.setCouponType(type);
        row.setThresholdAmount(new BigDecimal(threshold));
        row.setDiscountValue(new BigDecimal(value));
        row.setDiscountUnit(unit);
        row.setMaxDiscountAmount(cap == null ? null : new BigDecimal(cap));
        row.setEnabled(true);
        return row;
    }

    @Test
    @DisplayName("满减券：达门槛减固定额；未达门槛 409")
    void fullCoupon() {
        OrderMapper.CouponTemplateRow tpl = template("full", "100", "20", "amount_off", null);

        assertThat(OrderPricing.couponDiscount(tpl, new BigDecimal("100.00"), NOW))
                .isEqualByComparingTo("20.00");

        assertThatThrownBy(() -> OrderPricing.couponDiscount(tpl, new BigDecimal("99.99"), NOW))
                .as("门槛判定用的是 >=，99.99 应拒绝")
                .isInstanceOf(BizException.class)
                .extracting(e -> ((BizException) e).getErrorCode())
                .isEqualTo(ErrorCode.CONFLICT);
    }

    @Test
    @DisplayName("门槛边界：恰好等于门槛可以减")
    void thresholdBoundary() {
        OrderMapper.CouponTemplateRow tpl = template("full", "100.00", "20", "amount_off", null);
        assertThat(OrderPricing.couponDiscount(tpl, new BigDecimal("100.00"), NOW))
                .isEqualByComparingTo("20.00");
    }

    @Test
    @DisplayName("折扣券：rate_bp=9000 表示 9 折（减 10%），并按封顶截断")
    void discountCouponWithCap() {
        OrderMapper.CouponTemplateRow capped = template("discount", "0", "9000", "rate_bp", "15");
        // 200 × (10000-9000)/10000 = 20，但封顶 15
        assertThat(OrderPricing.couponDiscount(capped, new BigDecimal("200.00"), NOW))
                .isEqualByComparingTo("15.00");

        OrderMapper.CouponTemplateRow uncapped = template("discount", "0", "8750", "rate_bp", null);
        // 100 × 12.5% = 12.5
        assertThat(OrderPricing.couponDiscount(uncapped, new BigDecimal("100.00"), NOW))
                .isEqualByComparingTo("12.50");
    }

    @Test
    @DisplayName("无门槛券：直接减固定额，且减免不超过商品总额")
    void freeCouponNeverExceedsGoods() {
        OrderMapper.CouponTemplateRow tpl = template("free", "0", "30", "amount_off", null);
        assertThat(OrderPricing.couponDiscount(tpl, new BigDecimal("10.00"), NOW))
                .isEqualByComparingTo("10.00");
    }

    @Test
    @DisplayName("应付 = 商品 − 优惠 + 运费，最低 0，统一两位小数")
    void payableRounding() {
        assertThat(OrderPricing.payable(new BigDecimal("100.01"), new BigDecimal("0.01"),
                BigDecimal.ZERO)).isEqualByComparingTo("100.00");
        assertThat(OrderPricing.payable(new BigDecimal("10.00"), new BigDecimal("30.00"),
                BigDecimal.ZERO)).isEqualByComparingTo("0.00");
        assertThat(OrderPricing.payable(new BigDecimal("100.00"), new BigDecimal("20.00"),
                new BigDecimal("8"))).isEqualByComparingTo("88.00");
    }

    @Test
    @DisplayName("子单分摊：合计等于总优惠，尾差补到最后一个子单")
    void allocateKeepsTotal() {
        BigDecimal[] parts = OrderPricing.allocate(new BigDecimal("20.00"),
                new BigDecimal[]{new BigDecimal("33.33"), new BigDecimal("33.33"), new BigDecimal("33.34")});

        // 前两笔各 6.67（6.666 四舍五入），最后一笔兜住尾差 20 − 13.34 = 6.66
        assertThat(parts[0]).isEqualByComparingTo("6.67");
        assertThat(parts[1]).isEqualByComparingTo("6.67");
        assertThat(parts[2]).isEqualByComparingTo("6.66");
        BigDecimal sum = parts[0].add(parts[1]).add(parts[2]);
        assertThat(sum).as("分摊合计必须等于总优惠").isEqualByComparingTo("20.00");
    }

    @Test
    @DisplayName("折扣券参数非法不会被静默当成满减")
    void rateCouponUsesRateUnit() {
        OrderMapper.CouponTemplateRow tpl = template("discount", "50", "9500", "rate_bp", null);
        // 50 门槛先判定；200 满足 → 200 × 5% = 10
        assertThat(OrderPricing.couponDiscount(tpl, new BigDecimal("200.00"), NOW))
                .isEqualByComparingTo("10.00");
        assertThatThrownBy(() -> OrderPricing.couponDiscount(tpl, new BigDecimal("10.00"), NOW))
                .isInstanceOf(BizException.class)
                .extracting(e -> ((BizException) e).getErrorCode())
                .isEqualTo(ErrorCode.CONFLICT);
    }
}
