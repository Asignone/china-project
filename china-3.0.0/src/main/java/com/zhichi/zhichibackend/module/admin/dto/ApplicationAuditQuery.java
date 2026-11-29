package com.zhichi.zhichibackend.module.admin.dto;

import lombok.Data;

/**
 * 入驻申请审核队列查询条件（P3 · 店铺与匠人审核）。
 *
 * <p>与匠人端"我的申请"的关键差别：<b>没有申请人约束</b>。管理员看的是跨用户队列，
 * {@code status} 缺省为 {@code pending}（审核台默认只看待办），显式传空串表示不过滤。
 *
 * <p>分页口径与 {@link ProductAuditQuery} 保持一致：{@code page} 从 1 开始、{@code page_size} 夹在 1–100。
 */
@Data
public class ApplicationAuditQuery {

    /** pending / approved / rejected / withdrawn；null = 全部 */
    private String status = "pending";
    /** 申请单号 / 店铺名 / 联系人 模糊匹配 */
    private String keyword;
    private int page = 1;
    private int pageSize = 20;

    public void setStatus(String status) {
        // 空串视为"不过滤"；缺省（不传该参数）由字段初值 pending 承担
        this.status = blankToNull(status);
    }

    public void setKeyword(String keyword) {
        this.keyword = blankToNull(keyword);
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

    private static String blankToNull(String v) {
        if (v == null) {
            return null;
        }
        String t = v.trim();
        return t.isEmpty() ? null : t;
    }
}
