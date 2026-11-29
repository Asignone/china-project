package com.zhichi.zhichibackend.module.favorite.vo;

import lombok.Data;

import java.util.List;

/**
 * 收藏的店铺（字段对齐 {@code pages/favorites} 店铺卡片）：
 * {@code sid / shopName / level / levelText / artisan / city / fans / intro / avatarText / hue}。
 *
 * <p>{@code avatarText} 是头像兜底字（与 {@code ShopVO} 同一规则：取匠人姓名首字，缺省「匠」）；
 * {@code hue} 取店内首个在售作品的渐变色，没有作品时给空串，页面样式本身有兜底色。
 */
@Data
public class FavoriteShopVO {

    /** 店铺对外编号 shop_no，前端用它跳店铺页 / 取消收藏 */
    private String sid;
    private Long id;
    private String shopName;
    private String artisan;
    private String level;
    private String levelText;
    private String city;
    private Integer fans;
    private String intro;
    private String avatarUrl;
    private String avatarText;
    private List<String> hue;
    /** 收藏时间（epoch 毫秒） */
    private Long favAt;
}
