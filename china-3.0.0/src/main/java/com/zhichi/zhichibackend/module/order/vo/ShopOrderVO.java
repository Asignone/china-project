package com.zhichi.zhichibackend.module.order.vo;

import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 店铺子单视图（W6-4）。
 *
 * <p>{@code status} 跟随主单：创建时 {@code unpaid}，支付成功后 {@code paid}，
 * 之后按主单的合法边同步为 {@code shipped} / {@code completed} / {@code cancelled}。
 * （{@code shop_orders.status} 的列注释原只列了 paid 起的取值，本批新增 {@code unpaid}，
 * 已在 W6-4 报告中登记，未执行 DDL 修改注释。）
 */
@Getter
@Setter
public class ShopOrderVO {

    private String id;
    private String shopOrderNo;
    private String shopId;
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
}
