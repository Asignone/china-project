package com.zhichi.zhichibackend.module.order.vo;

import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;

/**
 * 订单列表里的商品行缩略（P0-1）。
 *
 * <p>全部取自 {@code order_item} 的**快照列**，不 JOIN 当前 product 表：
 * 作品改价/改名/下架后，历史订单必须仍显示下单时的样子。
 */
@Getter
@Setter
public class OrderItemBriefVO {

    private String productId;
    private String title;
    private String cover;
    private String shopName;
    private BigDecimal unitPrice;
    private Integer quantity;
    private BigDecimal lineAmount;
}
