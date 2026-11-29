package com.zhichi.zhichibackend.module.content.dto;

import lombok.Data;

import java.math.BigDecimal;

/**
 * 平台代报名入参（管理员替商家报名活动）。
 *
 * <p>{@code shopId} 必须是真实存在的店铺（外键约束）；{@code discount} 沿用库语义（0.85 = 8.5 折），
 * 0 表示无额外让利。席位上限与重复报名由 Service 判定。
 */
@Data
public class ActivityApplicationCreateRequest {

    private Long shopId;
    private Integer worksCount;
    private BigDecimal discount;
}
