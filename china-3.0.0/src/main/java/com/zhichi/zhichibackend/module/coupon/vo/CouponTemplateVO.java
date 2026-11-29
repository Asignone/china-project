package com.zhichi.zhichibackend.module.coupon.vo;

import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 券模板视图（W6-3）。
 *
 * <p>字段与 {@code coupon_template} 一一对应（camelCase），金额用 {@link BigDecimal}：
 * 前端展示与对账都必须拿到精确值，浮点会在"满 100 减 20"这类边界上抖动。
 *
 * <p>{@code scopes} 是模板的适用范围（多行），不是单个 ID：一张券可同时限定
 * 多个场景/工艺/作品，读取侧（未来实装）按 {@code scope_type + scope_ref_id} 匹配。
 */
@Getter
@Setter
public class CouponTemplateVO {

    private String id;
    private String couponCode;
    private String name;
    /** full 满减 / discount 折扣 / free 无门槛 */
    private String couponType;
    private BigDecimal thresholdAmount;
    private BigDecimal discountValue;
    /** amount_off 元 / rate_bp 折扣率万分比 */
    private String discountUnit;
    private BigDecimal maxDiscountAmount;
    private Integer totalQuantity;
    private Integer perUserLimit;
    private Integer claimedCount;
    private Integer usedCount;
    private String note;
    private LocalDateTime startsAt;
    private LocalDateTime endsAt;
    private Boolean enabled;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
    private List<ScopeVO> scopes;

    @Getter
    @Setter
    public static class ScopeVO {
        private String scopeType;
        private String scopeRefId;
        /** 类目编码（如 tea / teapot），前端用它做回写与展示映射；product 类型时为 null。 */
        private String scopeCode;
        /** 类目名称；类目已被删除或 product 类型时为 null。 */
        private String scopeName;
    }
}
