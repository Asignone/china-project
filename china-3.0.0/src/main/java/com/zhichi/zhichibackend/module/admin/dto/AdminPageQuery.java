package com.zhichi.zhichibackend.module.admin.dto;

import com.zhichi.zhichibackend.common.exception.BizException;

import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * 平台后台列表查询的公共分页与时间窗参数。
 *
 * <p>存在的理由：订单 / 售后 / 仲裁 / 结算 / 广告 / 竞价 / 类目七八个后台列表的分页口径必须一致，
 * 各页各写一份 {@code page<=0 ? 1 : page} 迟早漂移成"有人允许 page_size=5000，有人允许 20"。
 *
 * <p><b>上限 100</b>：后台列表不是导出接口。需要全量时走统计接口，不要靠翻页拼大数据。
 *
 * <p><b>时间窗用 {@code yyyy-MM-dd}</b>（与前端日期选择器一致）：{@code from} 取当日 00:00:00，
 * {@code to} 取次日 00:00:00 作为开区间上界——这样"选到同一天"能包含当天全部数据，
 * 不会因为 {@code <= 23:59:59.999} 与毫秒精度对不上而漏掉最后一毫秒。
 */
public class AdminPageQuery {

    private int page = 1;
    private int pageSize = 20;
    /** 创建时间下界（含），yyyy-MM-dd；空 = 不限 */
    private String from;
    /** 创建时间上界（不含次日零点），yyyy-MM-dd；空 = 不限 */
    private String to;

    public int getPage() {
        return page;
    }

    public void setPage(int page) {
        this.page = Math.max(1, page);
    }

    public int getPageSize() {
        return pageSize;
    }

    public void setPageSize(int pageSize) {
        this.pageSize = Math.min(100, Math.max(1, pageSize));
    }

    public String getFrom() {
        return from;
    }

    public void setFrom(String from) {
        this.from = blankToNull(from);
    }

    public String getTo() {
        return to;
    }

    public void setTo(String to) {
        this.to = blankToNull(to);
    }

    public int offset() {
        return (page - 1) * pageSize;
    }

    /** 下界转 {@link LocalDateTime}；解析失败直接 400，不做"猜一个默认值"的兜底。 */
    public LocalDateTime fromTime() {
        return parseBound(from, "from");
    }

    /** 上界 {@code +1 天}（开区间），见类注释。 */
    public LocalDateTime toTimeExclusive() {
        LocalDateTime bound = parseBound(to, "to");
        return bound == null ? null : bound.plusDays(1);
    }

    private static LocalDateTime parseBound(String value, String field) {
        if (value == null) {
            return null;
        }
        try {
            return LocalDate.parse(value).atStartOfDay();
        } catch (RuntimeException e) {
            throw BizException.invalidParam(field + " 必须是 yyyy-MM-dd 格式的日期");
        }
    }

    /** 空白归一化为 null：前端清空筛选时传的是空串，不该被当作"匹配空字符串"。 */
    protected static String blankToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
