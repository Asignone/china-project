package com.zhichi.zhichibackend.module.aftersale.mapper;

import lombok.Data;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 售后域读写（W6-6，不含退款执行）。
 *
 * <p><b>资金边界</b>：本 Mapper <b>不提供</b> {@code refund_transaction}、{@code refunded_amount}、
 * 订单 {@code refunding} 状态的任何写入方法——退款执行按 D-07（支付未接入）与 D-08/P-06
 * （双人复核未设计）**硬阻塞**，本批只落售后申请与协商性状态流转，不碰资金。
 *
 * <p><b>并发</b>：{@code uk_aftersale_item}（{@code aftersale_id, order_item_id}）是"同一订单行
 * 只能出现在一张售后单里"的库级保障；服务层另用「该订单行存在未结案售后」预查给出可读文案，
 * 并发下以唯一键 + 状态谓词兜底。
 */
@Mapper
public interface AftersaleMapper {

    /* ---------------- 申请 ---------------- */

    /** 定位订单（带回买家/店铺/实付金额），用于申请时的归属与金额校验。 */
    OrderRow selectOrderForAftersale(@Param("orderNo") String orderNo);

    /** 订单商品行（按 product_id 定位），带回该行金额快照。 */
    List<ItemRow> selectOrderItems(@Param("orderId") long orderId);

    /** 该订单行是否已有「未结案」售后单（pending/agreed/inspecting/refunding 都算未结案）。 */
    int countOpenAftersaleByItem(@Param("orderItemId") long orderItemId);

    int insertAftersale(RequestRow row);

    int insertAftersaleItem(ItemLineRow row);

    int insertAftersaleEvidence(EvidenceRow row);

    /* ---------------- 读 ---------------- */

    /** 按售后单号读（无归属过滤，调用方自行判归属）。 */
    RequestRow selectByNo(@Param("no") String no);

    /** 按售后单号读 + 锁（状态流转前）。 */
    RequestRow selectByNoForUpdate(@Param("no") String no);

    /** 买家视角列表：本人申请的售后单。 */
    List<RequestRow> selectByBuyer(@Param("buyerId") long buyerId);

    /** 商家视角列表：本店相关售后单（订单里含本店的子单）。 */
    List<RequestRow> selectByShop(@Param("shopIds") List<Long> shopIds);

    /** 平台视角列表：全部售后单（admin）。 */
    List<RequestRow> selectAll();

    List<ItemLineRow> selectItems(@Param("aftersaleId") long aftersaleId);

    List<EvidenceRow> selectEvidence(@Param("aftersaleId") long aftersaleId);

    List<StatusLogRow> selectStatusLogs(@Param("aftersaleId") long aftersaleId);

    /* ---------------- 状态流转（仅非退款边） ---------------- */

    /**
     * 状态流转（带源状态谓词）。
     *
     * <p><b>只允许非退款边</b>：{@code pending→agreed}、{@code pending→rejected}、
     * {@code agreed→rejected}。{@code refunding}、{@code done}、{@code inspecting}（验货后必接退款）
     * 不在本方法允许集内，由服务层拒绝。
     *
     * @return 1 = 成功；0 = 源状态已变
     */
    int updateStatus(@Param("id") long id,
                     @Param("fromStatus") String fromStatus,
                     @Param("toStatus") String toStatus,
                     @Param("approvedAmount") BigDecimal approvedAmount,
                     @Param("resolvedAt") LocalDateTime resolvedAt);

    int insertStatusLog(StatusLogRow row);

    /* ---------------- 行对象 ---------------- */

    @Data
    class OrderRow {
        private Long id;
        private String orderNo;
        private String status;
        private Long buyerUserId;
        private BigDecimal paidAmount;
        private BigDecimal refundedAmount;
        private BigDecimal payableAmount;
    }

    @Data
    class ItemRow {
        private Long id;
        private Long shopOrderId;
        private Long productId;
        private Long shopId;
        private String title;
        private BigDecimal unitPrice;
        private Integer quantity;
        private BigDecimal lineAmount;
    }

    @Data
    class RequestRow {
        private Long id;
        private String aftersaleNo;
        private Long orderId;
        private Long shopOrderId;
        /** 所属店铺（用于商家归属判定）。 */
        private Long shopId;
        private Long applicantUserId;
        private String type;
        private String reasonCode;
        private String description;
        private BigDecimal requestedAmount;
        private BigDecimal approvedAmount;
        private String status;
        private LocalDateTime createdAt;
        private LocalDateTime resolvedAt;
        /** 读侧联表带出的订单号/买家昵称，用于列表展示。 */
        private String orderNo;
        private String shopName;
        private String buyerNickname;
    }

    @Data
    class ItemLineRow {
        private Long id;
        private Long aftersaleId;
        private Long orderItemId;
        private Integer quantity;
        private BigDecimal requestedAmount;
    }

    @Data
    class EvidenceRow {
        private Long id;
        private Long aftersaleId;
        private Long submitterUserId;
        private String objectKey;
        private String mediaType;
        private String note;
        private LocalDateTime createdAt;
    }

    @Data
    class StatusLogRow {
        private Long id;
        private Long aftersaleId;
        private Long actorUserId;
        private String fromStatus;
        private String toStatus;
        private String note;
        private LocalDateTime createdAt;
    }
}
