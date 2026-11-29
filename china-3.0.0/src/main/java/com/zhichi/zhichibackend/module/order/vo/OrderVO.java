package com.zhichi.zhichibackend.module.order.vo;

import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 订单视图（W6-4）。
 *
 * <p><b>状态只用库值</b>（F-01）：{@code unpaid/paid/shipped/completed/cancelled/refunding/closed}。
 * 前端负责映射成"待付款/待发货…"，后端不出现 {@code done} / {@code afterSale} 等别名。
 *
 * <p><b>手机号只回掩码</b>：{@code receiverPhoneMask} 由服务端解密后掩码，
 * 明文手机号不出现在任何响应里（与地址接口同一口径）。
 */
@Getter
@Setter
public class OrderVO {

    private String orderNo;
    private String clientRequestId;
    private String status;
    private BigDecimal goodsAmount;
    private BigDecimal couponDiscountAmount;
    private BigDecimal shippingFee;
    private BigDecimal payableAmount;
    private BigDecimal paidAmount;
    private BigDecimal refundedAmount;
    private String couponId;
    private Integer itemCount;
    private String buyerNote;

    private String receiverName;
    private String receiverPhoneMask;
    private String receiverProvince;
    private String receiverCity;
    private String receiverDistrict;
    private String receiverDetail;

    /** 支付超时时间；已支付/已取消的单子仍保留该字段供前端展示"何时失效"。 */
    private LocalDateTime payExpireAt;
    private LocalDateTime createdAt;
    private LocalDateTime paidAt;
    private LocalDateTime completedAt;
    private LocalDateTime cancelledAt;

    private List<ShopOrderVO> shops;
    private List<OrderItemVO> items;
    private List<OrderStatusLogVO> logs;
}
