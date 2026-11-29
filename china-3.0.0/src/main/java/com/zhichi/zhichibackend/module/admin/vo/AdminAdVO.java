package com.zhichi.zhichibackend.module.admin.vo;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 后台投放计划（同时用于列表与详情）。
 *
 * <p>字段与 {@code ad_campaign} 一一对应，不加派生中文状态：
 * 码值（draft/online/paused/offline）是唯一判定依据，中文由前端 {@code labels.ts} 统一映射。
 *
 * <p>{@code positionCode} 与 {@code positionName} 由 JOIN {@code ad_position} 带回，
 * 前端筛选/展示不需要再查一次广告位字典。
 */
@Data
public class AdminAdVO {

    private String campaignNo;
    private Long shopId;
    private String shopName;
    private String positionCode;
    private String positionName;
    private String title;
    private String subtitle;
    private String mediaKey;
    private String linkType;
    private String linkId;
    private String scheduleType;
    private LocalDateTime startsAt;
    private LocalDateTime endsAt;
    private BigDecimal budget;
    private BigDecimal dailyBudget;
    private BigDecimal bidAmount;
    private Integer weight;
    private String status;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
