package com.zhichi.zhichibackend.module.content.vo;

import lombok.Data;

import java.time.LocalDateTime;

/**
 * 公告出参（P6 · C 线）。
 *
 * <p>字段与 {@code platform_announcement} 对齐，不做展示层加工（状态文案/时间格式由前端负责），
 * 额外带 {@code readCount}（{@code announcement_read} 聚合，只读）。
 */
@Data
public class AnnouncementVO {

    private Long id;
    private String title;
    private String content;
    /** notice / rule / activity / maintenance */
    private String type;
    /** all / customer / artisan */
    private String audienceScope;
    private Boolean isTop;
    /** draft / scheduled / published / withdrawn */
    private String status;
    private LocalDateTime scheduledAt;
    private LocalDateTime publishedAt;
    private LocalDateTime withdrawnAt;
    private LocalDateTime createdAt;
    /** 已读数（来自 announcement_read，非本表字段） */
    private Integer readCount;
}
