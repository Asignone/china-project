package com.zhichi.zhichibackend.module.order.service;

import com.zhichi.zhichibackend.common.exception.BizException;
import com.zhichi.zhichibackend.common.exception.ErrorCode;
import com.zhichi.zhichibackend.module.order.mapper.OrderMapper;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;

/**
 * 计价（W6-4，纯函数，无 IO）。
 *
 * <p><b>三条口径</b>（全部由服务端计算，前端传入的金额一律不参与）：
 * <ol>
 *   <li>商品总额 = Σ(库中价格 × 数量)，单价取 {@code product.price}，不取前端报价；</li>
 *   <li>优惠 = 按券模板类型计算，受门槛与封顶约束；折扣券沿用 W6-3 的
 *       {@code rate_bp} 语义（9000 = 9 折，减免 = 金额 ×(10000−rate_bp)/10000）；</li>
 *   <li>应付 = max(0, 商品总额 − 优惠 + 运费)，运费本批恒 0（平台设置无运费项，
 *       未接运费规则，见 W6-4 报告遗留）。</li>
 * </ol>
 *
 * <p>所有中间结果统一 {@code scale=2, HALF_UP}：与 {@code decimal(12,2)} 列口径一致，
 * 避免"库里 99.99、响应里 99.989999"的对账差异。
 */
public final class OrderPricing {

    private static final BigDecimal RATE_BASE = new BigDecimal("10000");

    private OrderPricing() {
    }

    /** 统一金额精度（与 decimal(12,2) 对齐）。 */
    public static BigDecimal money(BigDecimal value) {
        return value == null ? BigDecimal.ZERO : value.setScale(2, RoundingMode.HALF_UP);
    }

    /**
     * 计算券的减免金额。
     *
     * @param template     券模板（已确认启用且在有效期内）
     * @param goodsAmount  商品总额
     * @param now          判定时间（由调用方传入，便于测试）
     * @return 减免金额（≥0 且 ≤ 商品总额）
     * @throws BizException 门槛不足 → 409/40901（不满足使用条件）
     */
    public static BigDecimal couponDiscount(OrderMapper.CouponTemplateRow template,
                                            BigDecimal goodsAmount,
                                            LocalDateTime now) {
        BigDecimal goods = money(goodsAmount);
        BigDecimal threshold = template.getThresholdAmount() == null
                ? BigDecimal.ZERO : template.getThresholdAmount();
        if (goods.compareTo(threshold) < 0) {
            throw new BizException(ErrorCode.CONFLICT,
                    "订单金额未达到该券使用门槛（需满 " + money(threshold).toPlainString() + " 元）");
        }

        BigDecimal discount;
        if ("rate_bp".equals(template.getDiscountUnit())) {
            BigDecimal rate = template.getDiscountValue() == null
                    ? BigDecimal.ZERO : template.getDiscountValue();
            // 减免 = 金额 ×(10000−rate)/10000
            discount = goods.multiply(RATE_BASE.subtract(rate))
                    .divide(RATE_BASE, 2, RoundingMode.HALF_UP);
        } else {
            discount = money(template.getDiscountValue());
        }

        if (template.getMaxDiscountAmount() != null
                && discount.compareTo(template.getMaxDiscountAmount()) > 0) {
            discount = money(template.getMaxDiscountAmount());
        }
        if (discount.signum() < 0) {
            discount = BigDecimal.ZERO;
        }
        if (discount.compareTo(goods) > 0) {
            discount = goods;
        }
        return money(discount);
    }

    /** 应付金额：商品总额 − 优惠 + 运费，最低 0。 */
    public static BigDecimal payable(BigDecimal goodsAmount, BigDecimal discount, BigDecimal shippingFee) {
        BigDecimal payable = money(goodsAmount)
                .subtract(money(discount))
                .add(money(shippingFee));
        return payable.signum() < 0 ? BigDecimal.ZERO : money(payable);
    }

    /** 按商品金额占比把平台级优惠分摊到子单（尾差补到最后一个子单，保证合计相等）。 */
    public static BigDecimal[] allocate(BigDecimal totalDiscount, BigDecimal[] shopGoodsAmounts) {
        BigDecimal[] result = new BigDecimal[shopGoodsAmounts.length];
        BigDecimal totalGoods = BigDecimal.ZERO;
        for (BigDecimal amount : shopGoodsAmounts) {
            totalGoods = totalGoods.add(money(amount));
        }
        BigDecimal allocated = BigDecimal.ZERO;
        for (int i = 0; i < shopGoodsAmounts.length; i++) {
            if (i == shopGoodsAmounts.length - 1) {
                result[i] = money(totalDiscount).subtract(allocated);
            } else if (totalGoods.signum() == 0) {
                result[i] = BigDecimal.ZERO;
            } else {
                result[i] = money(totalDiscount).multiply(money(shopGoodsAmounts[i]))
                        .divide(totalGoods, 2, RoundingMode.HALF_UP);
            }
            allocated = allocated.add(result[i]);
        }
        return result;
    }
}
