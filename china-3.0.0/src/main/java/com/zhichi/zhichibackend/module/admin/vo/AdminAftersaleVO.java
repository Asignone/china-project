package com.zhichi.zhichibackend.module.admin.vo;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 后台售后列表行。
 *
 * <p>{@code typeText}/{@code statusText} 只做展示；判定与筛选一律用码值。
 * 这两个中文映射与 {@code AftersaleService} 的内部字典保持一致（同一批码值），
 * 码值本身由后端返回，前端不再自行拼中文。
 *
 * <p>{@code agingHours} 是"距创建已过去多少小时"（已结案则算到结案时刻），
 * 用来让运营一眼看出挂了多久；它不做任何超时判定——超时判定属于业务规则，本阶段未定义。
 */
@Data
public class AdminAftersaleVO {

    private String no;
    private String orderNo;
    private Long shopId;
    private String shopName;
    private String buyerNickname;
    private String type;
    private String typeText;
    private String reason;
    private String desc;
    private BigDecimal requestedAmount;
    private BigDecimal approvedAmount;
    private String status;
    private String statusText;
    private Long agingHours;
    private LocalDateTime createdAt;
    private LocalDateTime resolvedAt;
}
