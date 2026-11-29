package com.zhichi.zhichibackend.module.aftersale.vo;

import lombok.Data;

import java.math.BigDecimal;
import java.util.List;

/**
 * 售后单（W6-6）。
 *
 * <p>字段对齐前端 `pages/aftersale/aftersale.js` 的 `record` 与 `progress` 展示需要：
 * {@code no/orderNo/status/statusText/type/typeText/reason/desc/imgs/amount/createdAt}。
 * 追加 {@code items}（售后明细）与 {@code logs}（状态流水）供详情页展示。
 *
 * <p><b>不含退款凭证/渠道信息</b>：退款执行未落地，此处不伪造 {@code refundNo} 等字段。
 */
@Data
public class AftersaleVO {

    private String no;
    private String orderNo;
    private String shopName;
    private String type;
    private String typeText;
    private String reason;
    private String desc;
    /** 申请退款金额（买家填写的 requested_amount） */
    private BigDecimal amount;
    /** 商家核定金额（agree 时写入，未核定为 null） */
    private BigDecimal approvedAmount;
    private String status;
    private String statusText;
    private List<String> imgs;
    private List<ItemVO> items;
    private List<LogVO> logs;
    /** yyyy-MM-dd HH:mm */
    private String createdAt;

    @Data
    public static class ItemVO {
        private String orderItemId;
        private String productId;
        private String title;
        private Integer quantity;
        private BigDecimal amount;
    }

    @Data
    public static class LogVO {
        private String fromStatus;
        private String toStatus;
        private String note;
        /** yyyy-MM-dd HH:mm */
        private String at;
    }
}
