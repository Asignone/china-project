package com.zhichi.zhichibackend.common.util;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

/**
 * 时间格式化。对外统一输出 "yyyy-MM-dd HH:mm"，避免前后端时区/格式歧义。
 */
public final class Dates {

    private static final DateTimeFormatter MINUTE = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("yyyy-MM-dd");

    private Dates() {
    }

    public static String minute(LocalDateTime time) {
        return time == null ? "" : time.format(MINUTE);
    }

    public static String day(LocalDateTime time) {
        return time == null ? "" : time.format(DAY);
    }

    /** 出生年份等只关心年份的场景 */
    public static String year(Integer year) {
        return year == null ? "" : String.valueOf(year);
    }
}
