package com.zhichi.zhichibackend.module.content.vo;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 运营活动出参。
 *
 * <p>详情接口会带 {@code applications} 与 {@code result}；列表接口只带计数，避免列表页拉全量报名。
 */
@Data
public class ActivityVO {

    private Long id;
    /** 活动编号（AC + 序列，唯一） */
    private String activityNo;
    private String title;
    /** discount / new_arrival / festival / live */
    private String activityType;
    private String description;
    /** 横幅 objectKey（P1 媒体方案；空串表示未配） */
    private String bannerKey;
    private LocalDateTime startsAt;
    private LocalDateTime endsAt;
    /** draft / enrolling / online / ended */
    private String status;
    private Integer slots;
    /** 最低让利，库语义（0.90 = 9 折） */
    private BigDecimal minDiscount;
    private LocalDateTime createdAt;

    /** 报名总数 */
    private Integer applicationCount;
    /** 已通过报名数 */
    private Integer approvedCount;
    /** 待审核报名数 */
    private Integer pendingCount;

    /** 仅详情返回 */
    private List<ActivityApplicationVO> applications;
    /** 仅详情返回；未回收为 null */
    private ActivityResultVO result;
}
