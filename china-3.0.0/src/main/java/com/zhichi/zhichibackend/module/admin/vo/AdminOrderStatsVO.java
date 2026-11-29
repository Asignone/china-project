package com.zhichi.zhichibackend.module.admin.vo;

import lombok.Data;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 订单概览统计。
 *
 * <p>口径说明（写在类上，避免前端各自解释）：
 * <ul>
 *   <li>{@code byStatus} 固定 7 个键（{@code OrderStatuses.ALL}），库中没有的状态补 0，
 *       前端不必写 {@code ?? 0}；</li>
 *   <li>{@code todayCreated} / {@code todayPaidAmount} 按<b>自然日</b>统计
 *       （00:00:00 起，时区取 JVM 默认 = Asia/Shanghai）；</li>
 *   <li>{@code overdueUnpaid} 与惰性关单同一判定：{@code unpaid} 且已过 {@code pay_expire_at}；</li>
 *   <li>{@code todayPaidAmount} 是"今天支付的金额合计"，不是"今天的营收"——退款不回冲，
 *       退款口径见财务模块的结算/流水，这里不做净额推算。</li>
 * </ul>
 */
@Data
public class AdminOrderStatsVO {

    private long total;
    /** 7 个状态全量，缺省 0 */
    private Map<String, Long> byStatus = new LinkedHashMap<>();
    private long todayCreated;
    private BigDecimal todayPaidAmount = BigDecimal.ZERO;
    private long overdueUnpaid;
    /** 处理中的售后单总数 */
    private long openAftersale;
    /** 未解除的风控标签总数（按标签行计，不按订单去重） */
    private long openFlags;
}
