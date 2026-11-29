package com.zhichi.zhichibackend.module.content.service;

import com.zhichi.zhichibackend.common.exception.BizException;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;

/**
 * 运营内容的时间入参解析（P6 · C 线）。
 *
 * <p>为什么要单独一个类：公告的定时发布、活动的起止时间都从前端字符串来，
 * 两种来源格式不同（{@code 2026-11-14T09:00:00} 与 {@code 2026-11-14}），
 * 各写一份 {@code LocalDateTime.parse} 必然出现"一个接口能收、另一个 500"。
 *
 * <p>约定：
 * <ul>
 *   <li>只解析，不做业务校验（"必须晚于当前时间"由 Service 按各自状态机判断）；</li>
 *   <li>纯日期按天解释：开始取 {@code 00:00:00}，结束取 {@code 23:59:59}
 *       （页面用日期选择器，结束日应当包含当天）；</li>
 *   <li>无法解析一律 400/40001，不静默当成 null——否则"定时发布"会被悄悄变成"立即发布"。</li>
 * </ul>
 */
final class ContentTimes {

    private static final DateTimeFormatter DATE_TIME_SPACE =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private static final DateTimeFormatter DATE_TIME_MINUTE_SPACE =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

    private ContentTimes() {
    }

    /**
     * 解析为日期时间；null / 空白返回 null（表示"不设置"）。
     *
     * @param raw   原始字符串
     * @param field 字段名，仅用于错误提示
     * @param endOfDay 纯日期时是否取当天 23:59:59
     */
    static LocalDateTime parse(String raw, String field, boolean endOfDay) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String s = raw.trim();
        try {
            if (s.length() == 10) {
                LocalDate d = LocalDate.parse(s);
                return endOfDay ? d.atTime(LocalTime.of(23, 59, 59)) : d.atStartOfDay();
            }
            if (s.indexOf('T') > 0) {
                return LocalDateTime.parse(s);
            }
            if (s.length() == 16) {
                return LocalDateTime.parse(s, DATE_TIME_MINUTE_SPACE);
            }
            return LocalDateTime.parse(s, DATE_TIME_SPACE);
        } catch (DateTimeParseException e) {
            throw BizException.invalidParam(field + "格式不正确（支持 2026-11-14 或 2026-11-14T09:00:00）");
        }
    }
}
