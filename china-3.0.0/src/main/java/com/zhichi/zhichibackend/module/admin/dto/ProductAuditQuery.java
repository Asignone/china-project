package com.zhichi.zhichibackend.module.admin.dto;

import lombok.Data;

/**
 * 平台商品审核列表查询条件（P3）。
 *
 * <p>与匠人端 {@code ProductManageQuery} 的关键差别：<b>没有 sid 必填</b>。
 * 管理员不属于任何店铺，审核队列天然跨店铺；{@code shopId} 只是可选筛选。
 */
@Data
public class ProductAuditQuery {

    /** draft / pending / on_sale / off_shelf / rejected；空 = 全部 */
    private String status;
    private String keyword;
    /** 可选：只看某家店的作品 */
    private Long shopId;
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
