package com.zhichi.zhichibackend.module.order.vo;

import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 订单列表项（P0-1 读侧）。
 *
 * <p>字段都是"列表页真正会渲染的"：状态、金额汇总、件数、商品行缩略、子单店铺。
 * 不返回收货人、留言、状态流水——那些只在详情里给，列表不承担详情职责。
 *
 * <p>金额字段全部由库值直接映射（{@code OrderPricing.money} 统一 scale），
 * 不在列表层重算，避免与详情/下单三处口径不一致。
 */
@Getter
@Setter
public class OrderListVO {

    private String orderNo;
    /** 7 个库值之一（F-01），不做文案映射。 */
    private String status;
    private Integer itemCount;
    private BigDecimal goodsAmount;
    private BigDecimal couponDiscountAmount;
    private BigDecimal shippingFee;
    private BigDecimal payableAmount;
    private BigDecimal paidAmount;
    private BigDecimal refundedAmount;
    private LocalDateTime payExpireAt;
    private LocalDateTime createdAt;
    private LocalDateTime paidAt;
    private LocalDateTime completedAt;
    private LocalDateTime cancelledAt;

    private List<OrderItemBriefVO> items;
    private List<OrderShopBriefVO> shops;
}
