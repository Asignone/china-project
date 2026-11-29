package com.zhichi.zhichibackend.module.admin.dto;

import lombok.Data;

/**
 * 店铺审核队列查询条件（P3 · 店铺与匠人审核）。
 *
 * <p>与 C 端 {@code /shops} 的口径差别：管理端看<b>全部状态 + 含测试店</b>，
 * 因此 {@code status} 缺省为 null（全部），{@code isTest} 缺省为 null（不限）。
 */
@Data
public class ShopAuditQuery {

    /** pending / active / suspended / closed；null = 全部 */
    private String status;
    /** 店铺名 / 店铺编号 / 店主昵称 模糊匹配 */
    private String keyword;
    /** true 只看测试店，false 只看正式店，null 不限 */
    private Boolean isTest;
    private int page = 1;
    private int pageSize = 20;

    public void setStatus(String status) {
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
