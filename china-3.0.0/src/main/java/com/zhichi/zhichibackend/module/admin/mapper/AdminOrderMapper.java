package com.zhichi.zhichibackend.module.admin.mapper;

import lombok.Data;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 平台后台 · 订单与异常订单数据访问。
 *
 * <p><b>为什么新增 mapper 而不是往 {@code OrderMapper} 里加方法</b>：
 * {@code OrderMapper} 的每条 SQL 都在下单/状态流转的事务与锁语义里，已经过隔离验收；
 * 后台读侧是纯 SELECT（外加风控标记两处写），职责与并发假设都不同。
 * 混进去会让"哪些语句持有行锁"变得难以判断，因此单独一份。
 *
 * <p><b>本 mapper 不改订单状态</b>：没有 update orders/order_item/shop_orders 的语句。
 * 后台对订单的"写"只有风控标记（{@code order_risk_flag}）与人工备注（{@code order_risk_record}），
 * 都不参与订单状态机，也不触碰任何金额字段。
 *
 * <p><b>不返回收件电话明文</b>：{@code orders.receiver_phone} 是密文列（varbinary），
 * 后台列表与详情都不解密，需要联系买家走客服流程。
 */
@Mapper
public interface AdminOrderMapper {

    /* ============================================================
     * 列表 / 计数
     * ============================================================ */

    long countOrders(@Param("status") String status,
                     @Param("keyword") String keyword,
                     @Param("shopId") Long shopId,
                     @Param("createdFrom") LocalDateTime createdFrom,
                     @Param("createdTo") LocalDateTime createdTo,
                     @Param("riskOnly") boolean riskOnly);

    List<OrderRow> selectOrders(@Param("status") String status,
                                @Param("keyword") String keyword,
                                @Param("shopId") Long shopId,
                                @Param("createdFrom") LocalDateTime createdFrom,
                                @Param("createdTo") LocalDateTime createdTo,
                                @Param("riskOnly") boolean riskOnly,
                                @Param("offset") int offset,
                                @Param("limit") int limit);

    OrderRow selectOrderByNo(@Param("orderNo") String orderNo);

    /* ============================================================
     * 详情分片（一次一查，服务层组装，避免 N+1）
     * ============================================================ */

    List<ItemRow> selectItems(@Param("orderId") long orderId);

    List<ShopOrderRow> selectShopOrders(@Param("orderId") long orderId);

    List<LogRow> selectLogs(@Param("orderId") long orderId);

    List<FlagRow> selectFlags(@Param("orderId") long orderId);

    RiskRow selectRisk(@Param("orderId") long orderId);

    List<AftersaleRow> selectAftersales(@Param("orderId") long orderId);

    List<PaymentRow> selectPayments(@Param("orderId") long orderId);

    List<RefundRow> selectRefunds(@Param("orderId") long orderId);

    /* ============================================================
     * 统计（工作台 / 订单概览）
     * ============================================================ */

    /** 按状态分组计数；只返回库中出现过的状态，缺失状态的补齐交给服务层。 */
    List<StatusCount> countByStatus();

    /** 超时未支付：{@code unpaid} 且已过 {@code pay_expire_at}（与惰性关单同一判定口径）。 */
    long countOverdueUnpaid(@Param("now") LocalDateTime now);

    long countCreatedSince(@Param("since") LocalDateTime since);

    BigDecimal sumPaidSince(@Param("since") LocalDateTime since);

    /** 处理中的售后单（跨订单，供订单概览提示"有多少售后在跑"）。 */
    long countOpenAftersales();

    /** 未解除的风控标签数（跨订单）。 */
    long countOpenFlags();

    /* ============================================================
     * 风控标记（唯一的写入口）
     * ============================================================ */

    /** 人工打标：同单同码重复打标视为"重新打开"，不产生第二行。 */
    int upsertFlag(@Param("orderId") long orderId, @Param("flagCode") String flagCode);

    /** 解除标记（带 cleared_at IS NULL 谓词，重复解除返回 0）。 */
    int clearFlag(@Param("orderId") long orderId, @Param("flagId") long flagId);

    FlagRow selectFlag(@Param("orderId") long orderId, @Param("flagId") long flagId);

    /** 风险等级与人工备注：一单一条，重复提交即覆盖备注（保留处理人与时间）。 */
    int upsertRisk(@Param("orderId") long orderId,
                   @Param("riskLevel") String riskLevel,
                   @Param("manualNote") String manualNote,
                   @Param("handledBy") long handledBy);

    /* ============================================================
     * 行类型
     * ============================================================ */

    @Data
    class OrderRow {
        private Long id;
        private String orderNo;
        private String status;
        private Integer itemCount;
        private BigDecimal goodsAmount;
        private BigDecimal couponDiscountAmount;
        private BigDecimal shippingFee;
        private BigDecimal payableAmount;
        private BigDecimal paidAmount;
        private BigDecimal refundedAmount;
        private String buyerNote;
        private String receiverName;
        private String receiverProvince;
        private String receiverCity;
        private String receiverDistrict;
        private String receiverDetail;
        private LocalDateTime payExpireAt;
        private LocalDateTime createdAt;
        private LocalDateTime paidAt;
        private LocalDateTime completedAt;
        private LocalDateTime cancelledAt;
        private Long buyerUserId;
        private String buyerUserNo;
        private String buyerNickname;
        /** 逗号分隔的店铺名（子单去重后拼接） */
        private String shopNames;
        private Integer openFlagCount;
        private Integer openAftersaleCount;
    }

    @Data
    class ItemRow {
        private Long id;
        private Long shopOrderId;
        private Long productId;
        private String productNoSnapshot;
        private String titleSnapshot;
        private String coverSnapshot;
        private String shopNameSnapshot;
        private BigDecimal unitPrice;
        private Integer quantity;
        private BigDecimal lineAmount;
    }

    @Data
    class ShopOrderRow {
        private Long id;
        private String shopOrderNo;
        private Long shopId;
        private String shopName;
        private String status;
        private BigDecimal goodsAmount;
        private BigDecimal discountAmount;
        private BigDecimal shippingFee;
        private BigDecimal payableAmount;
        private String settleStatus;
        private LocalDateTime shippedAt;
        private LocalDateTime completedAt;
        private LocalDateTime createdAt;
        private String trackingNo;
        private String carrierName;
    }

    @Data
    class LogRow {
        private Long id;
        private String fromStatus;
        private String toStatus;
        private String actorType;
        private Long actorId;
        private String note;
        private LocalDateTime createdAt;
    }

    @Data
    class FlagRow {
        private Long id;
        private String flagCode;
        private String source;
        private LocalDateTime createdAt;
        private LocalDateTime clearedAt;
    }

    @Data
    class RiskRow {
        private String riskLevel;
        private String manualNote;
        private Long handledBy;
        private LocalDateTime handledAt;
        private LocalDateTime updatedAt;
    }

    @Data
    class AftersaleRow {
        private String aftersaleNo;
        private String type;
        private String status;
        private BigDecimal requestedAmount;
        private BigDecimal approvedAmount;
        private LocalDateTime createdAt;
        private LocalDateTime resolvedAt;
    }

    @Data
    class PaymentRow {
        private Long id;
        private String provider;
        private String providerTransactionNo;
        private BigDecimal amount;
        private String status;
        private LocalDateTime paidAt;
        private LocalDateTime createdAt;
    }

    @Data
    class RefundRow {
        private Long id;
        private BigDecimal amount;
        private String status;
        private String reason;
        private LocalDateTime refundedAt;
        private LocalDateTime createdAt;
    }

    @Data
    class StatusCount {
        private String status;
        private Long total;
    }
}
