package com.zhichi.zhichibackend.module.payment.vo;

import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * Mock 支付结果（W6-4）。
 *
 * <p><b>{@code mock} 必须回传</b>：调用方（前端/验收脚本）要能一眼看出"这次不是真实收款"。
 * 任何文档与汇报都不得把 {@code status=paid} 表述为"支付已接通"。
 *
 * <p>{@code idempotent=true} 表示本次是重复调用命中了已成功的交易，
 * 没有产生第二条支付记录（"重复调用不得重复产生支付成功结果"）。
 */
@Getter
@Setter
public class PaymentResultVO {

    private String orderNo;
    /** 订单状态（支付成功后为 paid）。 */
    private String status;
    private String provider;
    private String requestId;
    private BigDecimal amount;
    private LocalDateTime paidAt;
    /** true = 本次走的是 Mock 通道（非真实收款）。 */
    private boolean mock;
    /** true = 幂等命中，未产生新交易。 */
    private boolean idempotent;
}
