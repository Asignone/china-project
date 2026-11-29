package com.zhichi.zhichibackend.module.order.vo;

import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;

/**
 * 订单商品行视图（W6-4）。
 *
 * <p>所有展示字段都来自 {@code order_item} 的<b>下单快照</b>，不回查商品表：
 * 作品改价/改名/下架后，历史订单必须保持下单当时的样子。
 */
@Getter
@Setter
public class OrderItemVO {

    private String id;
    private String productId;
    private String productNo;
    private String title;
    private String cover;
    private String shopName;
    private BigDecimal unitPrice;
    private Integer quantity;
    private BigDecimal lineAmount;
}
