package com.zhichi.zhichibackend.module.admin.mapper;

import lombok.Data;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 平台后台 · 财务与结算数据访问（<b>纯只读</b>）。
 *
 * <p>本接口<b>没有任何</b> insert/update/delete：
 * <ul>
 *   <li>结算单的生成与打款属于资金动作，按 D-07（支付未接入）/D-08（双人复核未设计）尚未授权；</li>
 *   <li>后台可查看"应结多少、已结多少、平台流水怎么走"，但按不到"打款"按钮；</li>
 *   <li>任务约束明确"不触发真实付款或资金操作"，因此这里连"标记已结算"这样的状态写都不提供——
 *       它会直接影响对账口径，属于需要双人复核的动作。</li>
 * </ul>
 *
 * <p>数据都来自既有业务表（{@code shop_settlement}、{@code shop_settlement_item}、
 * {@code platform_ledger_entry}、{@code orders}、{@code shop_orders}），不新建汇总表、不预先聚合。
 */
@Mapper
public interface AdminFinanceMapper {

    /* ============================================================
     * 结算单
     * ============================================================ */

    long countSettlements(@Param("shopId") Long shopId,
                          @Param("status") String status,
                          @Param("periodFrom") LocalDate periodFrom,
                          @Param("periodTo") LocalDate periodTo);

    List<SettlementRow> selectSettlements(@Param("shopId") Long shopId,
                                          @Param("status") String status,
                                          @Param("periodFrom") LocalDate periodFrom,
                                          @Param("periodTo") LocalDate periodTo,
                                          @Param("offset") int offset,
                                          @Param("limit") int limit);

    SettlementRow selectSettlementByNo(@Param("settlementNo") String settlementNo);

    List<SettlementItemRow> selectSettlementItems(@Param("settlementId") long settlementId);

    /* ============================================================
     * 平台流水
     * ============================================================ */

    long countLedger(@Param("accountType") String accountType,
                     @Param("direction") String direction,
                     @Param("sourceType") String sourceType,
                     @Param("from") LocalDateTime from,
                     @Param("to") LocalDateTime to);

    List<LedgerRow> selectLedger(@Param("accountType") String accountType,
                                 @Param("direction") String direction,
                                 @Param("sourceType") String sourceType,
                                 @Param("from") LocalDateTime from,
                                 @Param("to") LocalDateTime to,
                                 @Param("offset") int offset,
                                 @Param("limit") int limit);

    /* ============================================================
     * 概览
     * ============================================================ */

    /** 结算单按状态汇总（count + payable 合计）。 */
    List<SettlementSummaryRow> summarizeSettlements();

    /** 交易汇总：已支付订单数与实付金额、累计退款、已完成订单数。 */
    TradeSummary selectTradeSummary();

    /** 待结算子单金额（{@code shop_orders.settle_status='pending'} 且子单已完成）。 */
    BigDecimal sumPendingSettle();

    /** 平台流水按方向汇总。 */
    List<LedgerDirectionRow> summarizeLedger();

    /* ============================================================
     * 行类型
     * ============================================================ */

    @Data
    class SettlementRow {
        private Long id;
        private String settlementNo;
        private Long shopId;
        private String shopName;
        private LocalDate periodStart;
        private LocalDate periodEnd;
        private BigDecimal grossAmount;
        private BigDecimal commissionAmount;
        private BigDecimal refundAmount;
        private BigDecimal payableAmount;
        private String status;
        private LocalDateTime paidAt;
        private LocalDateTime createdAt;
        private Long itemCount;
    }

    @Data
    class SettlementItemRow {
        private Long id;
        private Long orderId;
        private String orderNo;
        private String shopOrderNo;
        private BigDecimal amount;
        private BigDecimal commissionAmount;
        private BigDecimal refundAmount;
        private LocalDateTime createdAt;
    }

    @Data
    class LedgerRow {
        private Long id;
        private String entryNo;
        private String accountType;
        private String direction;
        private BigDecimal amount;
        private String sourceType;
        private Long sourceId;
        private LocalDateTime occurredAt;
    }

    @Data
    class SettlementSummaryRow {
        private String status;
        private Long total;
        private BigDecimal payableAmount;
    }

    @Data
    class TradeSummary {
        private Long paidOrderCount;
        private BigDecimal paidAmount;
        private BigDecimal refundedAmount;
        private Long completedOrderCount;
        private Long totalOrderCount;
    }

    @Data
    class LedgerDirectionRow {
        private String direction;
        private Long total;
        private BigDecimal amount;
    }
}
