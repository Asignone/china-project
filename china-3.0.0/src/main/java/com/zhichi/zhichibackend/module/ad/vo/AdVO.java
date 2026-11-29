package com.zhichi.zhichibackend.module.ad.vo;

import lombok.Data;

/**
 * 广告 / 推荐位素材。
 *
 * <p>字段对齐小程序首页 Hero 卡（data/products.js 的 heroCards）：
 * id / type / title / sub / cta / img / bg，同时保留投放原始字段便于后台复用。
 */
@Data
public class AdVO {

    private Long id;
    private String campaignNo;

    /** video 视频卡 / banner 图片卡（按素材后缀判断） */
    private String type;
    private String title;
    /** 副标题 */
    private String sub;
    /** 行动按钮文案 */
    private String cta;
    /** 素材地址 */
    private String img;
    /** 兜底底色（库中无字段，暂返回空串） */
    private String bg;

    /** work 作品 / shop 店铺 / page 站内页 / none */
    private String linkType;
    private String linkId;

    private String position;
    private Integer weight;
    private String startsAt;
    private String endsAt;
}
