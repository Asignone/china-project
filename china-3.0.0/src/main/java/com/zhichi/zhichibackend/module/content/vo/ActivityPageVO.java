package com.zhichi.zhichibackend.module.content.vo;

import lombok.Data;

import java.util.List;
import java.util.Map;

/**
 * 活动分页出参。
 *
 * <p>{@code stats}：draft / enrolling / online / ended / total / pendingApplications
 * （最后一项是活动报名的待审计数，用于运营台 KPI）。
 */
@Data
public class ActivityPageVO {

    private List<ActivityVO> list;
    private long total;
    private int page;
    private int pageSize;
    private Map<String, Object> stats;
}
