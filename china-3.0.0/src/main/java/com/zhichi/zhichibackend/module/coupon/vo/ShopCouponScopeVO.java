package com.zhichi.zhichibackend.module.coupon.vo;

import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 店铺券接受设置（W6-3，{@code shop_coupon_policy} + {@code shop_coupon_policy_scope}）。
 *
 * <p>{@code accepted=false} 表示本店不接受该平台券；{@code minThreshold} 是本店自己加的门槛
 * （在模板门槛之上再加一层，取两者较大值由下单侧判定）。
 */
@Getter
@Setter
public class ShopCouponScopeVO {

    private String shopId;
    private String templateId;
    private Boolean accepted;
    private BigDecimal minThreshold;
    private String note;
    private LocalDateTime updatedAt;
    private List<CouponTemplateVO.ScopeVO> scopes;
}
