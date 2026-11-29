package com.zhichi.zhichibackend.module.content.vo;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 活动报名出参。
 *
 * <p>{@code discount} 沿用库语义（0.85 = 8.5 折，0 = 无额外让利）；展示文案由前端拼装。
 */
@Data
public class ActivityApplicationVO {

    private Long id;
    private Long shopId;
    /** 关联店铺名（shop.name） */
    private String shopName;
    /** 关联店铺编号（shop.shop_no） */
    private String shopNo;
    /** pending / approved / rejected */
    private String status;
    private Integer worksCount;
    private BigDecimal discount;
    private String reviewNote;
    private LocalDateTime appliedAt;
    private LocalDateTime reviewedAt;
}
