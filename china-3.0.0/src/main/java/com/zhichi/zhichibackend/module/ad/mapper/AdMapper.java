package com.zhichi.zhichibackend.module.ad.mapper;

import lombok.Data;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 广告位 / 投放计划 / 事件上报（读模型 + 事件写入）。
 */
@Mapper
public interface AdMapper {

    /** 某广告位当前在投的计划（status=online 且在投放时段内） */
    List<AdRow> selectLive(@Param("positionCode") String positionCode, @Param("limit") int limit);

    int countCampaign(@Param("campaignId") Long campaignId);

    int insertEvent(@Param("campaignId") Long campaignId,
                    @Param("eventType") String eventType,
                    @Param("requestId") String requestId);

    @Data
    class AdRow {
        private Long id;
        private String campaignNo;
        private String title;
        private String subtitle;
        private String mediaKey;
        private String linkType;
        private String linkId;
        private String positionCode;
        private Integer weight;
        private LocalDateTime startsAt;
        private LocalDateTime endsAt;
    }
}
