package com.zhichi.zhichibackend.module.admin.vo;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 后台争议仲裁单（列表与详情共用）。
 *
 * <p>{@code verdictBlockedReason} 非空表示"当前不能在本模块做出裁决"，
 * 由后端给出原因（退款能力未接入），前端据此禁用按钮并显示说明。
 * 用后端字段而不是前端硬编码，是为了将来退款能力放开时只改一处。
 */
@Data
public class AdminDisputeVO {

    private String no;
    private String status;
    private String reasonCode;
    private String buyerClaim;
    private String sellerReply;
    private String verdictCode;
    private BigDecimal refundAmount;
    private String verdictNote;
    private String orderNo;
    private String aftersaleNo;
    private Long shopId;
    private String shopName;
    private String buyerNickname;
    private Long agingHours;
    private LocalDateTime escalatedAt;
    private LocalDateTime createdAt;
    private LocalDateTime resolvedAt;
    private LocalDateTime closedAt;

    /** 裁决能力是否可用；当前恒为 false，原因见 {@link #verdictBlockedReason} */
    private boolean verdictAvailable;
    private String verdictBlockedReason;

    /** 仅详情返回 */
    private List<NoteVO> notes;
    private List<TimelineVO> timeline;
    private List<EvidenceVO> evidence;

    @Data
    public static class NoteVO {
        private Long id;
        private Long actorUserId;
        private String actorNickname;
        private String tag;
        private String content;
        private LocalDateTime createdAt;
    }

    @Data
    public static class TimelineVO {
        private Long id;
        private Long actorUserId;
        private String eventCode;
        private String content;
        private LocalDateTime createdAt;
    }

    @Data
    public static class EvidenceVO {
        private Long id;
        private Long submitterUserId;
        private String objectKey;
        private String evidenceType;
        private String note;
        private LocalDateTime createdAt;
    }
}
