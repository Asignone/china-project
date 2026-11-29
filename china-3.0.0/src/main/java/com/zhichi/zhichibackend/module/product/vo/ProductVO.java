package com.zhichi.zhichibackend.module.product.vo;

import lombok.Data;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

/**
 * 作品（商品）视图对象。
 *
 * <p>字段名严格对齐小程序 data/products.js 的 works 结构，
 * 页面与 components/product-card 无需改动即可消费：
 * title / scene / craft / craftSub / region / sub / price / original /
 * level / artisan / hue / cover / tags / desc / spec / material。
 */
@Data
public class ProductVO {

    private Long id;
    private String productNo;
    private String title;

    /** 场景编码，如 tea */
    private String scene;
    /** 装饰工艺编码，如 glaze */
    private String craft;
    /** 工艺细分名称，如 汝窑天青 */
    private String craftSub;
    /** 产区编码，如 jingdezhen */
    private String region;

    /** 器形名称集合，对应 product_vessel */
    private List<String> sub;

    private BigDecimal price;
    private BigDecimal original;

    /** 匠人等级 code：cert / premium / master */
    private String level;

    private Artisan artisan;

    /** 卡片渐变色 [起, 止] */
    private List<String> hue;

    private String cover;
    private List<String> tags;
    private String desc;

    /** 规格，对应 product_attribute.attribute_group = 'spec' */
    private Map<String, String> spec;

    /** 材质与烧成四要素 */
    private Material material;

    /* ---------- 以下为详情/列表通用扩展字段 ---------- */

    /** 店铺对外编号（shop_no），前端跳店铺页用 */
    private String shopId;
    /** 现货 spot / 定制 custom */
    private String stockMode;
    private Integer inventory;
    /** 商品总已售（可重建汇总） */
    private Integer salesCount;
    private String sizeNote;
    /** 上架时间 yyyy-MM-dd HH:mm */
    private String publishedAt;

    /** 详情：画廊图 */
    private List<String> gallery;
    /** 详情：作品短视频 */
    private Video video;
    /** 详情：介绍图 */
    private List<String> introImgs;
    /** 详情：店铺摘要 */
    private ShopBrief shop;

    @Data
    public static class Artisan {
        private String name;
        /** 从业年限 */
        private Integer years;
        private String city;
        /** 好评率 */
        private BigDecimal rate;
    }

    @Data
    public static class Material {
        private String body;
        private String firing;
        private String surface;
        private String pigment;
    }

    @Data
    public static class Video {
        private String url;
        private String title;
        private String duration;
        private String poster;
    }

    @Data
    public static class ShopBrief {
        private String sid;
        private String shopName;
        private String artisan;
        private String level;
        private String levelText;
        private String city;
        private String cert;
    }
}
