package com.zhichi.zhichibackend.module.content.vo;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 活动效果出参（{@code activity_result} 一对一）。
 */
@Data
public class ActivityResultVO {

    private BigDecimal gmv;
    private Integer orderCount;
    private Integer buyerCount;
    private String note;
    private LocalDateTime collectedAt;
}
