package com.zhichi.zhichibackend.module.order.vo;

import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;

/**
 * 订单列表里的店铺子单缩略（P0-1）。
 *
 * <p>只给"这单拆给了哪几家店、各自什么状态"，装修/结算字段不进列表。
 */
@Getter
@Setter
public class OrderShopBriefVO {

    private String shopId;
    private String shopName;
    private String status;
    private BigDecimal payableAmount;
}
