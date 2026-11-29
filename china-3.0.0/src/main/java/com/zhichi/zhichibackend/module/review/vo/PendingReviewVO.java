package com.zhichi.zhichibackend.module.review.vo;

import lombok.Data;

/**
 * 待评价订单行（W6-5）。
 *
 * <p>字段按"评价页要用什么"裁剪：订单号用于提交评价时定位（{@code POST /reviews} 的
 * {@code order_no}），作品 id/标题/封面/店铺名用于页面渲染，完成时间用于排序展示。
 *
 * <p><b>不含金额</b>：评价与金额无关，多返一个金额字段就多一处泄露面。
 */
@Data
public class PendingReviewVO {

    private String orderNo;
    private String shopOrderNo;
    /** 订单商品行 id（字符串化，避免前端 JS 大整数精度丢失） */
    private String orderItemId;
    private String productId;
    private String title;
    private String cover;
    private String shopName;
    /** 完成时间 yyyy-MM-dd HH:mm */
    private String completedAt;
}
