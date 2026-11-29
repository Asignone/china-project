package com.zhichi.zhichibackend.module.admin.vo;

import lombok.Data;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 财务概览。
 *
 * <p>三个板块刻意分开，因为它们回答的是不同问题：
 * <ul>
 *   <li>{@code trade}：平台一共做了多少生意（订单口径，含退款列，但没有"净收入"这种推算值）；</li>
 *   <li>{@code settlements}：钱该给商家多少、给了多少（结算单口径）；</li>
 *   <li>{@code ledger}：平台自己的进出账（流水口径）。</li>
 * </ul>
 * 三者口径不同，<b>不做加总</b>——把"订单实付"和"结算应付"加在一起是最常见的财务看板错误。
 *
 * <p>{@code payoutsAvailable} 恒为 false 并附带原因：打款/标记已结算属资金动作，
 * 需支付接入与双人复核，本阶段不提供。前端据此隐藏按钮而不是给一个会失败的入口。
 */
@Data
public class AdminFinanceOverviewVO {

    private Trade trade = new Trade();
    private Map<String, SettlementSummary> settlements = new LinkedHashMap<>();
    /** 待结算子单金额合计（子单 completed 且 settle_status=pending） */
    private BigDecimal pendingSettleAmount = BigDecimal.ZERO;

    private LedgerSummary ledger = new LedgerSummary();

    private boolean payoutsAvailable;
    private String payoutsBlockedReason;

    @Data
    public static class Trade {
        private long totalOrderCount;
        private long paidOrderCount;
        private long completedOrderCount;
        private BigDecimal paidAmount = BigDecimal.ZERO;
        private BigDecimal refundedAmount = BigDecimal.ZERO;
    }

    @Data
    public static class SettlementSummary {
        private long count;
        private BigDecimal payableAmount = BigDecimal.ZERO;
    }

    @Data
    public static class LedgerSummary {
        private long inCount;
        private BigDecimal inAmount = BigDecimal.ZERO;
        private long outCount;
        private BigDecimal outAmount = BigDecimal.ZERO;
    }
}
