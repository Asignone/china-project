package com.zhichi.zhichibackend.module.admin.dto;

import com.zhichi.zhichibackend.common.exception.BizException;
import lombok.Data;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;

/**
 * 审计查询条件（P3 · 审计查询台）。
 *
 * <p>时间参数接受三种写法，避免调用方为了格式来回踩坑：
 * <ul>
 *   <li>{@code yyyy-MM-dd}：{@code from} 取当天 00:00:00，{@code to} 取当天 23:59:59.999；</li>
 *   <li>{@code yyyy-MM-dd HH:mm} / {@code yyyy-MM-dd HH:mm:ss}；</li>
 *   <li>ISO-8601 同形（{@code yyyy-MM-ddTHH:mm:ss}）。</li>
 * </ul>
 *
 * <p>动作码 / 对象类型是<b>精确匹配</b>：审计按动作聚合，模糊搜索会把"product.audit"与
 * "product.audit.xxx"混在一起，反而不可追责。
 */
@Data
public class AuditLogQuery {

    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("yyyy-MM-dd");
    private static final DateTimeFormatter MINUTE = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");
    private static final DateTimeFormatter SECOND = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    /** 动作码，如 application.decide / product.audit / user.disable */
    private String action;
    /** 对象类型，如 product / shop / user_account */
    private String targetType;
    /** 对象标识，如 P1001 / S000021 / U100005 */
    private String targetId;
    private Long actorUserId;
    /** 起始时间（含） */
    private LocalDateTime from;
    /** 结束时间（含） */
    private LocalDateTime to;

    private int page = 1;
    private int pageSize = 20;

    public void setAction(String action) {
        this.action = blankToNull(action);
    }

    public void setTargetType(String targetType) {
        this.targetType = blankToNull(targetType);
    }

    public void setTargetId(String targetId) {
        this.targetId = blankToNull(targetId);
    }

    /** 起始时间：只给日期时补到当天 00:00:00。 */
    public void setFrom(String raw) {
        this.from = parse(raw, true);
    }

    /** 结束时间：只给日期时补到当天 23:59:59.999（含当天全部记录）。 */
    public void setTo(String raw) {
        this.to = parse(raw, false);
    }

    public void setPage(int page) {
        this.page = Math.max(1, page);
    }

    public void setPageSize(int pageSize) {
        this.pageSize = Math.min(100, Math.max(1, pageSize));
    }

    public int offset() {
        return (page - 1) * pageSize;
    }

    private static LocalDateTime parse(String raw, boolean startOfDay) {
        String v = blankToNull(raw);
        if (v == null) {
            return null;
        }
        try {
            if (v.length() == 10) {
                LocalDate date = LocalDate.parse(v, DATE);
                return startOfDay ? date.atStartOfDay() : date.atTime(LocalTime.of(23, 59, 59, 999_000_000));
            }
            String normalized = v.replace('T', ' ');
            if (normalized.length() == 16) {
                return LocalDateTime.parse(normalized, MINUTE);
            }
            return LocalDateTime.parse(normalized, SECOND);
        } catch (DateTimeParseException e) {
            throw BizException.invalidParam(
                    "时间格式不正确：" + v + "（支持 yyyy-MM-dd、yyyy-MM-dd HH:mm、yyyy-MM-dd HH:mm:ss）");
        }
    }

    private static String blankToNull(String v) {
        if (v == null) {
            return null;
        }
        String t = v.trim();
        return t.isEmpty() ? null : t;
    }
}
