package com.zhichi.zhichibackend.module.admin.dto;

import com.zhichi.zhichibackend.common.exception.BizException;

import java.time.LocalDate;
import java.util.Set;

/**
 * 后台结算单列表查询。
 *
 * <p>时间窗用的是<b>账期</b>（date），不是创建时间：
 * 财务对账按"这批单属于哪个账期"找，而不是"这单是什么时候生成的结算记录"。
 * 判定为区间相交：{@code period_end >= from AND period_start <= to}。
 */
public class AdminSettlementQuery extends AdminPageQuery {

    private static final Set<String> STATUSES = Set.of("pending", "paid", "closed");

    private String status;
    private Long shopId;
    private String periodFrom;
    private String periodTo;

    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
        String normalized = blankToNull(status);
        if (normalized != null && !STATUSES.contains(normalized)) {
            throw BizException.invalidParam("不支持的结算状态：" + normalized);
        }
        this.status = normalized;
    }

    public Long getShopId() {
        return shopId;
    }

    public void setShopId(Long shopId) {
        this.shopId = shopId;
    }

    public String getPeriodFrom() {
        return periodFrom;
    }

    public void setPeriodFrom(String periodFrom) {
        this.periodFrom = blankToNull(periodFrom);
    }

    public String getPeriodTo() {
        return periodTo;
    }

    public void setPeriodTo(String periodTo) {
        this.periodTo = blankToNull(periodTo);
    }

    public LocalDate periodFromDate() {
        return parse(periodFrom, "period_from");
    }

    public LocalDate periodToDate() {
        return parse(periodTo, "period_to");
    }

    private static LocalDate parse(String value, String field) {
        if (value == null) {
            return null;
        }
        try {
            return LocalDate.parse(value);
        } catch (RuntimeException e) {
            throw BizException.invalidParam(field + " 必须是 yyyy-MM-dd 格式的日期");
        }
    }
}
