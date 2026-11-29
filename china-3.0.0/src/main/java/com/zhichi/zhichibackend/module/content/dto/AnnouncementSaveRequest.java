package com.zhichi.zhichibackend.module.content.dto;

import lombok.Data;

/**
 * 公告新建 / 编辑入参（P6 · C 线）。
 *
 * <p>只承载"可被管理员编辑"的字段：{@code status} / {@code createdBy} / 时间戳一律由服务端决定，
 * 请求体里即使带上也会被忽略（DTO 中不存在这些字段）。
 *
 * <p>枚举取值以库注释为准，不做同义兼容：
 * <ul>
 *   <li>{@code type}：notice / rule / activity / maintenance</li>
 *   <li>{@code audienceScope}：all / customer / artisan</li>
 * </ul>
 */
@Data
public class AnnouncementSaveRequest {

    private String title;
    private String content;
    private String type;
    private String audienceScope;
    private Boolean isTop;
    /**
     * 定时发布时间，ISO 形式（{@code 2026-11-14T09:00:00}）或 {@code 2026-11-14 09:00:00}。
     * 为空表示不定时：立即发布。
     */
    private String scheduledAt;
}
