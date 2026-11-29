package com.zhichi.zhichibackend.module.payment.mapper;

import lombok.Data;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 支付交易读写（W6-4）。
 *
 * <p><b>幂等靠 {@code uk_request_id}</b>：本批 Mock 支付的 {@code request_id} 固定为
 * {@code mock:<orderNo>}，因此"同一订单第二次确认支付"在数据库层就不可能写出第二条成功记录。
 * 这不是应用层去重，是唯一键仲裁。
 *
 * <p><b>不存任何支付凭据</b>：{@code raw_response} 只放本地事实（{@code {"mock":true}}），
 * 真实渠道接入时该字段才承载回调原文（届时需按脱敏规则处理）。
 */
@Mapper
public interface PaymentMapper {

    TransactionRow selectByRequestId(@Param("requestId") String requestId);

    /** 该订单在该通道下是否已有成功交易（幂等返回用）。 */
    TransactionRow selectSuccessByOrder(@Param("orderId") long orderId,
                                        @Param("provider") String provider);

    int insertTransaction(TransactionRow row);

    @Data
    class TransactionRow {
        private Long id;
        private Long orderId;
        private String provider;
        private String providerTransactionNo;
        private BigDecimal amount;
        /** pending / success / failed / closed */
        private String status;
        private String requestId;
        private LocalDateTime paidAt;
        private LocalDateTime createdAt;
        /** 回调/本地事实原文（JSON 字符串）；Mock 通道写 {"mock":true}。 */
        private String rawResponse;
    }
}
