package com.zhichi.zhichibackend.module.coupon.vo;

import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 「我的优惠券」视图（P0-1）。
 *
 * <p><b>status 是推导值，不是列值直出</b>：{@code user_coupon.status} 由核销动作维护，
 * 但"过期"没有定时任务刷库。因此这里以 {@code expires_at} 与当前时间共同判定：
 * 未使用且已过期 → {@code expired}。这样列表、结算、详情三处口径一致，
 * 也不会出现"过期了还显示未使用"。
 *
 * <p>模板字段是**下单时的承诺条件**，随券一起返回，前端不再自己拼模板。
 */
@Getter
@Setter
public class UserCouponVO {

    private String id;
    private String couponNo;
    private String templateId;
    /** unused / used / expired（推导后）。 */
    private String status;
    private LocalDateTime claimedAt;
    private LocalDateTime usedAt;
    private LocalDateTime expiresAt;

    private TemplateBrief template;

    @Getter
    @Setter
    public static class TemplateBrief {
        private String id;
        private String name;
        /** full 满减 / free 无门槛 / discount 折扣。 */
        private String couponType;
        private BigDecimal thresholdAmount;
        /** 与 discountUnit 配对：amount_off 时是减免金额，rate_bp 时是万分比（9000 = 9 折）。 */
        private BigDecimal discountValue;
        private String discountUnit;
        private BigDecimal maxDiscountAmount;
        private String note;
        private LocalDateTime startsAt;
        private LocalDateTime endsAt;
        private Boolean enabled;
    }
}
