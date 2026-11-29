package com.zhichi.zhichibackend.module.admin.vo;

import lombok.Data;

import java.time.LocalDateTime;

/**
 * 店铺审核台列表项（P3 · 店铺与匠人审核）。
 *
 * <p>比 C 端 {@code ShopVO} 多三样管理端才需要的：{@code isTest}（测试店标记）、
 * {@code ownerUserNo/ownerNickname}（店主是谁）、{@code productCount/pendingQualifications}
 * （影响审核/停业决策的规模）。不返回作品明细与形象素材——那是店铺页的事。
 */
@Data
public class AdminShopVO {

    private Long id;
    private String shopNo;
    private String name;
    /** personal / company */
    private String entityType;
    /** pending / active / suspended / closed */
    private String status;
    private String statusText;
    private String levelCode;
    private String city;
    private Integer foundedYear;
    /** 1=开发测试店，不进 C 端展示与统计 */
    private Boolean isTest;
    private Long ownerUserId;
    private String ownerUserNo;
    private String ownerNickname;
    /** 未软删作品数 */
    private Integer productCount;
    /** 待审资质文件数 */
    private Integer pendingQualifications;
    private LocalDateTime createdAt;
}
