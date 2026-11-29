package com.zhichi.zhichibackend.module.content.dto;

import lombok.Data;

import java.math.BigDecimal;

/**
 * 运营活动新建 / 编辑入参（P6 · C 线）。
 *
 * <p>状态不在入参里：新建恒为 {@code draft}，后续只能走
 * {@code POST /admin/activities/{id}/status} 按状态机流转。
 *
 * <p>{@code minDiscount} 沿用库语义（{@code DECIMAL(5,2)}，0.90 表示 9 折），
 * 取值范围 0–1；0 表示不限。
 */
@Data
public class ActivitySaveRequest {

    private String title;
    /** discount / new_arrival / festival / live */
    private String activityType;
    private String description;
    /** 活动横幅 objectKey（P1 媒体方案）；不传为空串 */
    private String bannerKey;
    /** 开始时间：{@code 2026-11-20} 或 {@code 2026-11-20 10:00:00} */
    private String startsAt;
    /** 结束时间，必须晚于开始时间 */
    private String endsAt;
    private Integer slots;
    private BigDecimal minDiscount;
}
