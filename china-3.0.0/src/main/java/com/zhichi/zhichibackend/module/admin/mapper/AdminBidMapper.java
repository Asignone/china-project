package com.zhichi.zhichibackend.module.admin.mapper;

import lombok.Data;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 平台后台 · 关键词竞价数据访问。
 *
 * <p>{@code keyword_bid} 此前只有表、没有代码（小程序 {@code admin-bid} 同样存在本地存储里）。
 * 本 mapper 是它第一次接真实库。
 *
 * <p><b>没有 delete</b>：{@code ad_stats_daily} 对 keyword_bid 是 {@code ON DELETE CASCADE}，
 * 物理删除会连带删掉该词的历史投放统计。后台"删除"落为 {@code status='disabled'}。
 *
 * <p>{@code quality_score} 由系统评估，后台只读：管理端不接受该字段，避免人工刷分。
 */
@Mapper
public interface AdminBidMapper {

    long countBids(@Param("status") String status,
                   @Param("keyword") String keyword,
                   @Param("shopId") Long shopId);

    List<Row> selectBids(@Param("status") String status,
                         @Param("keyword") String keyword,
                         @Param("shopId") Long shopId,
                         @Param("offset") int offset,
                         @Param("limit") int limit);

    Row selectById(@Param("id") long id);

    int insertBid(Row row);

    int updateBid(@Param("id") long id,
                  @Param("keyword") String keyword,
                  @Param("matchType") String matchType,
                  @Param("bidAmount") BigDecimal bidAmount,
                  @Param("dailyBudget") BigDecimal dailyBudget,
                  @Param("regionCode") String regionCode,
                  @Param("landingType") String landingType,
                  @Param("landingId") Long landingId,
                  @Param("startsAt") LocalDateTime startsAt,
                  @Param("endsAt") LocalDateTime endsAt);

    int updateStatus(@Param("id") long id, @Param("from") String from, @Param("to") String to);

    @Data
    class Row {
        private Long id;
        private Long shopId;
        private String shopName;
        private String keyword;
        private String matchType;
        private BigDecimal bidAmount;
        private Integer qualityScore;
        private String regionCode;
        private BigDecimal dailyBudget;
        private String landingType;
        private Long landingId;
        private String status;
        private LocalDateTime startsAt;
        private LocalDateTime endsAt;
        private LocalDateTime createdAt;
    }
}
