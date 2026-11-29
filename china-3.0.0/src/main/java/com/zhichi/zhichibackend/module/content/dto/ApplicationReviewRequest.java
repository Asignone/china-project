package com.zhichi.zhichibackend.module.content.dto;

import lombok.Data;

import java.math.BigDecimal;
import java.util.List;

/**
 * 活动报名审核入参（单条 / 批量共用）。
 *
 * <p>{@code decision} 只允许 approved / rejected（与库注释一致）。
 * 单条审核走路径上的 {@code applicationId}，批量审核走 {@code ids}。
 */
@Data
public class ApplicationReviewRequest {

    /** approved / rejected */
    private String decision;
    /** 审核意见；批量驳回时作为统一说明 */
    private String note;
    /** 批量审核时的报名 id 列表；单条审核忽略 */
    private List<Long> ids;
}
