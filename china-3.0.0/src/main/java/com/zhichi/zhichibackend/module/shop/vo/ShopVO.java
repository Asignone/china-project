package com.zhichi.zhichibackend.module.shop.vo;

import lombok.Data;

import java.math.BigDecimal;
import java.util.List;

/**
 * 店铺（匠人）视图对象。字段名对齐小程序 data/shops.js 的 shops 结构。
 */
@Data
public class ShopVO {

    /** 对外店铺编号（shop_no，如 S1），前端路由与收藏用的是它 */
    private String sid;
    /** 内部主键，仅服务端/后台使用 */
    private Long id;

    private String artisan;
    private String shopName;
    /** 头像文字（昵称首字），无头像图时的兜底 */
    private String avatarText;
    private String avatarUrl;

    private String level;
    private String levelText;
    /** 从业年限 */
    private Integer years;
    private String city;
    /** 好评率 */
    private BigDecimal rate;

    private String region;
    private String regionName;
    /** 卡片渐变色，取店内首件在售作品 */
    private List<String> hue;

    private String intro;
    private List<String> tags;
    private Video video;
    private String coverUrl;
    private List<String> introImgs;

    private Integer fans;
    /** 创立年份 */
    private Integer since;
    private String cert;
    /** 在售作品数 */
    private Integer worksCount;

    @Data
    public static class Video {
        private String url;
        private String title;
        private String duration;
        private String poster;
    }
}
