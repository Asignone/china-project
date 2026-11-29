package com.zhichi.zhichibackend.module.content.dto;

import lombok.Data;

import java.math.BigDecimal;

/**
 * 活动效果回收入参（对应既有 {@code activity_result}，一对一）。
 *
 * <p>回收即"结束活动"：与页面既有行为一致（回收后面板显示已结束 + 效果数据）。
 */
@Data
public class ActivityResultRequest {

    private BigDecimal gmv;
    private Integer orderCount;
    private Integer buyerCount;
    private String note;
}
