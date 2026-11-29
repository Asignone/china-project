package com.zhichi.zhichibackend.module.product.dto;

import lombok.Data;

/**
 * 作品列表查询条件。
 *
 * <p>参数名与小程序 repositories/catalog.repository.js 的 remote 实现一致：
 * scene / vessel / craft / craft_sub / region / shop_id / keyword / sort / page / page_size。
 * 空串视为未传（前端会把「全部」转成空串）。
 */
@Data
public class ProductQuery {

    /** 场景编码 */
    private String scene;
    /** 器形名称 */
    private String vessel;
    /** 工艺编码 */
    private String craft;
    /** 工艺细分名称 */
    private String craftSub;
    /** 产区编码 */
    private String region;
    /** 店铺内部主键（shop_id 传数字时解析到这里） */
    private Long shopId;
    /** 店铺对外编号（shop_id 传 S1 这类编号时解析到这里） */
    private String shopNo;
    private String keyword;
    /** recommend（默认）/ newest / priceAsc / priceDesc */
    private String sort;
    private int page = 1;
    private int pageSize = 50;

    public void setScene(String scene) {
        this.scene = blankToNull(scene);
    }

    public void setVessel(String vessel) {
        this.vessel = blankToNull(vessel);
    }

    public void setCraft(String craft) {
        this.craft = blankToNull(craft);
    }

    public void setCraftSub(String craftSub) {
        this.craftSub = blankToNull(craftSub);
    }

    public void setRegion(String region) {
        this.region = blankToNull(region);
    }

    public void setKeyword(String keyword) {
        String v = blankToNull(keyword);
        this.keyword = v == null ? null : v.trim();
    }

    public void setSort(String sort) {
        String v = blankToNull(sort);
        this.sort = v == null ? "recommend" : v;
    }

    /**
     * shop_id 既可能是内部主键，也可能是对外编号（前端店铺页用的是 sid）。
     * 统一在这里归一化，避免把「S1」直接当数字塞进 SQL。
     */
    public void setShopId(String raw) {
        String v = blankToNull(raw);
        if (v == null) {
            return;
        }
        v = v.trim();
        if (v.matches("\\d+")) {
            this.shopId = Long.valueOf(v);
        } else {
            this.shopNo = v;
        }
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
