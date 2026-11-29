package com.zhichi.zhichibackend.module.admin.mapper;

import lombok.Data;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 平台后台 · 广告位与投放计划数据访问。
 *
 * <p><b>与 {@code AdMapper} 的分工</b>：{@code AdMapper} 只服务 C 端"当前在投"一条查询
 * （{@code status='online'} + 时段内 + 广告位启用），是热点路径；后台要的是全部计划
 * （含草稿/暂停/过期）与写操作。两者混在一条 SQL 里会让 C 端查询带上后台的筛选分支，得不偿失。
 *
 * <p><b>删除策略</b>：{@code ad_stats_daily} 对 campaign 是 {@code ON DELETE CASCADE}，
 * 硬删会把历史投放数据一起带走。因此后台不提供物理删除，只提供 {@code offline}（下线）；
 * 页面文案也写"下线"，不写"删除"。
 */
@Mapper
public interface AdminAdMapper {

    List<PositionRow> selectPositions();

    PositionRow selectPositionByCode(@Param("positionCode") String positionCode);

    long countCampaigns(@Param("positionCode") String positionCode,
                        @Param("status") String status,
                        @Param("keyword") String keyword,
                        @Param("shopId") Long shopId);

    List<CampaignRow> selectCampaigns(@Param("positionCode") String positionCode,
                                      @Param("status") String status,
                                      @Param("keyword") String keyword,
                                      @Param("shopId") Long shopId,
                                      @Param("offset") int offset,
                                      @Param("limit") int limit);

    CampaignRow selectCampaignByNo(@Param("campaignNo") String campaignNo);

    long countByStatus(@Param("status") String status);

    /** 生成 {@code AD + yyMMdd + 4 位序号} 风格的编号；同日前缀下取当前最大值 +1。 */
    String selectMaxCampaignNoByPrefix(@Param("prefix") String prefix);

    int insertCampaign(CampaignRow row);

    /** 字段级更新：只改传入的非 null 字段，未传字段保持原值。 */
    int updateCampaign(@Param("campaignNo") String campaignNo,
                       @Param("title") String title,
                       @Param("subtitle") String subtitle,
                       @Param("mediaKey") String mediaKey,
                       @Param("linkType") String linkType,
                       @Param("linkId") String linkId,
                       @Param("startsAt") LocalDateTime startsAt,
                       @Param("endsAt") LocalDateTime endsAt,
                       @Param("weight") Integer weight,
                       @Param("positionId") Long positionId);

    /** 带源状态谓词的状态更新；0 行 = 并发变化或非法源状态。 */
    int updateStatus(@Param("campaignNo") String campaignNo,
                     @Param("from") String from,
                     @Param("to") String to);

    @Data
    class PositionRow {
        private Long id;
        private String positionCode;
        private String name;
        private Integer slotCount;
        private String pricingModel;
        private Boolean enabled;
        /** 该位下计划数（后台展示用） */
        private Long campaignCount;
    }

    @Data
    class CampaignRow {
        private Long id;
        private String campaignNo;
        private Long shopId;
        private String shopName;
        private Long positionId;
        private String positionCode;
        private String positionName;
        private String title;
        private String subtitle;
        private String mediaKey;
        private String linkType;
        private String linkId;
        private String scheduleType;
        private LocalDateTime startsAt;
        private LocalDateTime endsAt;
        private BigDecimal budget;
        private BigDecimal dailyBudget;
        private BigDecimal bidAmount;
        private Integer weight;
        private String status;
        private LocalDateTime createdAt;
        private LocalDateTime updatedAt;
    }
}
