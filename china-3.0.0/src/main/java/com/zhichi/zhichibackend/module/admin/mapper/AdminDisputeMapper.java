package com.zhichi.zhichibackend.module.admin.mapper;

import lombok.Data;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 平台后台 · 争议仲裁数据访问。
 *
 * <p><b>这张表此前没有任何后端代码</b>（小程序 {@code admin-dispute} 把争议单存在
 * {@code wx.storage} 里，{@code dispute_case} 一直是空表）。本 mapper 是它第一次接真实库，
 * 因此只开放<b>读 + 备注</b>两类语句：
 *
 * <ul>
 *   <li>读：争议单、往来备注、时间线、凭证；</li>
 *   <li>写：追加备注（{@code dispute_note}）与对应时间线（{@code dispute_timeline}）——
 *       这两张表是"过程记录"，不改变任何业务结果；</li>
 *   <li><b>不写</b> {@code dispute_case.verdict_code / refund_amount / resolved_at}：
 *       裁决必然牵动退款金额，而退款执行按 D-07/D-08 仍被阻塞。写进库却不退钱，
 *       等于给买家一个"已裁决"的假承诺，比不写更糟。</li>
 * </ul>
 */
@Mapper
public interface AdminDisputeMapper {

    long countDisputes(@Param("status") String status,
                       @Param("keyword") String keyword,
                       @Param("createdFrom") LocalDateTime createdFrom,
                       @Param("createdTo") LocalDateTime createdTo);

    List<Row> selectDisputes(@Param("status") String status,
                             @Param("keyword") String keyword,
                             @Param("createdFrom") LocalDateTime createdFrom,
                             @Param("createdTo") LocalDateTime createdTo,
                             @Param("offset") int offset,
                             @Param("limit") int limit);

    Row selectByNo(@Param("disputeNo") String disputeNo);

    List<NoteRow> selectNotes(@Param("disputeId") long disputeId);

    List<TimelineRow> selectTimeline(@Param("disputeId") long disputeId);

    List<EvidenceRow> selectEvidence(@Param("disputeId") long disputeId);

    List<StatusCount> countByStatus();

    int insertNote(@Param("disputeId") long disputeId,
                   @Param("actorUserId") long actorUserId,
                   @Param("tag") String tag,
                   @Param("content") String content);

    int insertTimeline(@Param("disputeId") long disputeId,
                       @Param("actorUserId") long actorUserId,
                       @Param("eventCode") String eventCode,
                       @Param("content") String content);

    @Data
    class Row {
        private Long id;
        private String disputeNo;
        private String status;
        private String reasonCode;
        private String buyerClaim;
        private String sellerReply;
        private String verdictCode;
        private BigDecimal refundAmount;
        private String verdictNote;
        private LocalDateTime escalatedAt;
        private LocalDateTime createdAt;
        private LocalDateTime resolvedAt;
        private LocalDateTime closedAt;
        private String orderNo;
        private String aftersaleNo;
        private String shopName;
        private Long shopId;
        private String buyerNickname;
        private Long agingHours;
    }

    @Data
    class NoteRow {
        private Long id;
        private Long actorUserId;
        private String actorNickname;
        private String tag;
        private String content;
        private LocalDateTime createdAt;
    }

    @Data
    class TimelineRow {
        private Long id;
        private Long actorUserId;
        private String eventCode;
        private String content;
        private LocalDateTime createdAt;
    }

    @Data
    class EvidenceRow {
        private Long id;
        private Long submitterUserId;
        private String objectKey;
        private String evidenceType;
        private String note;
        private LocalDateTime createdAt;
    }

    @Data
    class StatusCount {
        private String status;
        private Long total;
    }
}
