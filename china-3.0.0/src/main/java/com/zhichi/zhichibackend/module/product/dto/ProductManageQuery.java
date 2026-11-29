package com.zhichi.zhichibackend.module.product.dto;

import lombok.Data;

/**
 * 匠人端作品管理列表查询条件（P2）。
 *
 * <p>{@code sid} 必填：一人多店是合法模型（U-10），后端不替调用方"挑一家店"，
 * 否则同一账号两次请求可能落到不同店铺。sid 由服务层解析为 shopId 后再做成员校验。
 */
@Data
public class ProductManageQuery {

    /** 店铺对外编号（路由 sid），由服务层解析为内部 shopId */
    private String sid;
    private Long shopId;
    /** draft / pending / on_sale / off_shelf / rejected；空 = 全部 */
    private String status;
    private String keyword;
    private int page = 1;
    private int pageSize = 20;

    public void setSid(String sid) {
        this.sid = blankToNull(sid);
    }

    public void setStatus(String status) {
        this.status = blankToNull(status);
    }

    public void setKeyword(String keyword) {
        String v = blankToNull(keyword);
        this.keyword = v == null ? null : v;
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
