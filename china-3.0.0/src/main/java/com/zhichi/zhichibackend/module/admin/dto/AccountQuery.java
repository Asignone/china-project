package com.zhichi.zhichibackend.module.admin.dto;

import lombok.Data;

/**
 * 用户管理列表查询条件（P3 · 用户管理）。
 *
 * <p>五个筛选维度各有明确用途：{@code role} 让"匠人审核队列"复用同一个接口（{@code role=artisan}），
 * {@code status} 看禁用账号，{@code keyword} 按编号/昵称找 {@code isTest} 区分测试号。
 */
@Data
public class AccountQuery {

    /** customer / artisan / admin；null = 不限 */
    private String role;
    /** active / disabled；null = 不限（注销账号不进列表） */
    private String status;
    /** 用户编号 / 昵称 模糊匹配 */
    private String keyword;
    /** true 只看测试号，false 只看正式号，null 不限 */
    private Boolean isTest;
    private int page = 1;
    private int pageSize = 20;

    public void setRole(String role) {
        this.role = blankToNull(role);
    }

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
