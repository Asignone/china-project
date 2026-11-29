package com.zhichi.zhichibackend.module.admin.vo;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 后台订单列表行。
 *
 * <p>为什么独立于 {@code OrderListVO}：买家/卖家列表只需要"我的单长什么样"，
 * 后台要的是"这笔单有没有风险、有没有在跑售后、涉及哪几家店"。
 * 硬把后台字段塞进 C 端 VO 会让小程序多收一堆它不该看到的运营字段。
 *
 * <p>{@code overdue} 由服务层按 {@code pay_expire_at} 与当前时间比对得出，
 * 口径与 {@code OrderService} 的惰性关单一致（同一列、同一比较），不做第二套判定。
 */
@Data
public class AdminOrderListItemVO {

    private String orderNo;
    private String status;
    /** 展示用中文；码值仍是唯一判定依据 */
    private String statusText;
    private Long buyerUserId;
    private String buyerUserNo;
    private String buyerNickname;
    /** 涉及店铺名（逗号分隔）；未拆单为空串 */
    private String shopNames;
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
    /** 未解除的风控标签数 */
    private Integer openFlagCount;
    /** 处理中的售后单数（pending/agreed/inspecting/refunding） */
    private Integer openAftersaleCount;
    /** 超时未支付 */
    private Boolean overdue;
}
