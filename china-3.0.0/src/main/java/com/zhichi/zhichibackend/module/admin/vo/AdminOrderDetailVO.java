package com.zhichi.zhichibackend.module.admin.vo;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 后台订单详情（读侧聚合）。
 *
 * <p>一次请求把后台判单需要的七块数据都带回来：明细、子单、状态流水、风控标签、人工备注、
 * 售后单、支付/退款流水。分成七个接口会让详情页发起七次请求，且任何一块失败都要在前端
 * 决定"是部分展示还是整页失败"——这里一次返回，缺块给空列表，语义更清楚。
 *
 * <p><b>不含收件电话</b>：{@code orders.receiver_phone} 是密文列，后台不解密。
 * 需要联系买家时走客服流程，不靠后台接口外发号码。
 *
 * <p><b>所有金额字段只读</b>：本 VO 没有任何对应写接口，后台不在这里改价、改运费或退款。
 */
@Data
public class AdminOrderDetailVO {

    private String orderNo;
    private String status;
    private String statusText;

    private Long buyerUserId;
    private String buyerUserNo;
    private String buyerNickname;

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
    private Boolean overdue;

    private List<ItemVO> items;
    private List<ShopOrderVO> shopOrders;
    private List<LogVO> logs;
    private List<FlagVO> flags;
    private RiskVO risk;
    private List<AftersaleVO> aftersales;
    private List<PaymentVO> payments;
    private List<RefundVO> refunds;

    @Data
    public static class ItemVO {
        private Long id;
        private Long shopOrderId;
        private Long productId;
        private String productNo;
        private String title;
        private String cover;
        private String shopName;
        private BigDecimal unitPrice;
        private Integer quantity;
        private BigDecimal lineAmount;
    }

    @Data
    public static class ShopOrderVO {
        private Long id;
        private String shopOrderNo;
        private Long shopId;
        private String shopName;
        private String status;
        private BigDecimal goodsAmount;
        private BigDecimal discountAmount;
        private BigDecimal shippingFee;
        private BigDecimal payableAmount;
        /** pending 待结算 / settled 已结算 */
        private String settleStatus;
        private String trackingNo;
        private String carrierName;
        private LocalDateTime shippedAt;
        private LocalDateTime completedAt;
        private LocalDateTime createdAt;
    }

    @Data
    public static class LogVO {
        private Long id;
        private String fromStatus;
        private String toStatus;
        private String actorType;
        private Long actorId;
        private String note;
        private LocalDateTime createdAt;
    }

    @Data
    public static class FlagVO {
        private Long id;
        private String flagCode;
        /** auto 自动 / manual 人工 */
        private String source;
        private LocalDateTime createdAt;
        private LocalDateTime clearedAt;
    }

    @Data
    public static class RiskVO {
        /** low / medium / high */
        private String riskLevel;
        private String manualNote;
        private Long handledBy;
        private LocalDateTime handledAt;
        private LocalDateTime updatedAt;
    }

    @Data
    public static class AftersaleVO {
        private String aftersaleNo;
        private String type;
        private String status;
        private BigDecimal requestedAmount;
        private BigDecimal approvedAmount;
        private LocalDateTime createdAt;
        private LocalDateTime resolvedAt;
    }

    @Data
    public static class PaymentVO {
        private Long id;
        private String provider;
        private String providerTransactionNo;
        private BigDecimal amount;
        private String status;
        private LocalDateTime paidAt;
        private LocalDateTime createdAt;
    }

    @Data
    public static class RefundVO {
        private Long id;
        private BigDecimal amount;
        private String status;
        private String reason;
        private LocalDateTime refundedAt;
        private LocalDateTime createdAt;
    }
}
