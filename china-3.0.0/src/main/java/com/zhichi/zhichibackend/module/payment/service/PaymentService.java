package com.zhichi.zhichibackend.module.payment.service;

import com.zhichi.zhichibackend.common.exception.BizException;
import com.zhichi.zhichibackend.common.exception.ErrorCode;
import com.zhichi.zhichibackend.module.order.mapper.OrderMapper;
import com.zhichi.zhichibackend.module.order.service.OrderExpiryService;
import com.zhichi.zhichibackend.module.payment.mapper.PaymentMapper;
import com.zhichi.zhichibackend.module.payment.provider.PaymentProvider;
import com.zhichi.zhichibackend.module.payment.vo.PaymentResultVO;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;

/**
 * 支付服务（W6-4）。
 *
 * <p><b>只做 Mock 确认支付</b>：真实支付（下单取支付参数、回调验签、查单、退款、对账）
 * 不在本批范围。通道能力由 {@link PaymentProvider} 决定，本类不判断"是否生产"——
 * Mock 路由只在 {@code PAYMENT_MOCK_ENABLED=true} 时注册，
 * 且通道实现会以 {@code 503/50204} 明确失败。
 *
 * <p><b>为什么它是独立服务而不是订单状态接口的别名</b>（F-06）：
 * 它<b>不</b>接受目标状态参数，只做"确认这一笔支付"；它写 {@code payment_transaction}、
 * 以 system 身份写状态流水、并走 {@code markPaid}（带 {@code from_status='unpaid'} 谓词）。
 * 任何人调 {@code /orders/{no}/status {to:"paid"}} 只会拿到 409。
 *
 * <p><b>幂等</b>：{@code payment_transaction.request_id = "mock:" + orderNo} 命中
 * {@code uk_request_id}，数据库层保证"同一订单只可能有一条成功交易"。
 * 重复调用返回 200 + {@code idempotent=true}，不再写第二条。
 */
@Service
public class PaymentService {

    private static final Logger log = LoggerFactory.getLogger(PaymentService.class);

    private static final String STATUS_SUCCESS = "success";
    private static final String REQUEST_PREFIX = "mock:";

    private final PaymentProvider provider;
    private final PaymentMapper paymentMapper;
    private final OrderMapper orderMapper;
    private final OrderExpiryService expiryService;

    public PaymentService(PaymentProvider provider, PaymentMapper paymentMapper,
                          OrderMapper orderMapper, OrderExpiryService expiryService) {
        this.provider = provider;
        this.paymentMapper = paymentMapper;
        this.orderMapper = orderMapper;
        this.expiryService = expiryService;
    }

    /**
     * 确认 Mock 支付。
     *
     * @param actorId 调用者（必须是通过验签身份取出的买家本人）
     * @param orderNo 订单号
     */
    @Transactional
    public PaymentResultVO mockPay(long actorId, String orderNo) {
        // 通道可用性前置判定：不可用时直接 503/50204，不产生任何写入
        provider.ensureAvailable();

        // 惰性关单：先非锁定读 → 独立事务关单（提交）→ 再加锁（顺序不可换，见 OrderExpiryService）
        OrderMapper.OrderRow snapshot = orderMapper.selectOrderByNo(orderNo);
        if (snapshot == null || snapshot.getBuyerUserId() == null
                || snapshot.getBuyerUserId() != actorId) {
            throw BizException.notFound("订单");
        }
        boolean expiredBefore = expiryService.isExpired(snapshot);
        if (expiredBefore) {
            expiryService.closeExpired(orderNo);
        }

        OrderMapper.OrderRow order = orderMapper.selectOrderForUpdate(orderNo);
        if (order == null || order.getBuyerUserId() == null || order.getBuyerUserId() != actorId) {
            // 他人订单按 404（不确认存在性）
            throw BizException.notFound("订单");
        }

        String requestId = REQUEST_PREFIX + order.getOrderNo();
        PaymentMapper.TransactionRow existing =
                paymentMapper.selectSuccessByOrder(order.getId(), provider.providerName());
        if (existing != null) {
            log.info("Mock 支付幂等命中 orderNo={} txnId={}", orderNo, existing.getId());
            return toVO(order, existing, true);
        }

        if (!"unpaid".equals(order.getStatus())) {
            // 刚被本请求的惰性关单关掉：给出"超时"而不是笼统的状态冲突，前端提示才准确
            if (expiredBefore) {
                throw new BizException(ErrorCode.CONFLICT, "订单已超时关闭，无法支付");
            }
            throw new BizException(ErrorCode.CONFLICT,
                    "订单当前状态为 " + order.getStatus() + "，不可支付");
        }
        // 过期订单不得支付（Q-03）：竞态窗口内仍过期 → 本次失败，下次请求会关单
        if (expiryService.isExpired(order)) {
            throw new BizException(ErrorCode.CONFLICT, "订单已超时关闭，无法支付");
        }

        LocalDateTime now = LocalDateTime.now();
        PaymentMapper.TransactionRow txn = new PaymentMapper.TransactionRow();
        txn.setOrderId(order.getId());
        txn.setProvider(provider.providerName());
        txn.setProviderTransactionNo(null);
        txn.setAmount(order.getPayableAmount());
        txn.setStatus(STATUS_SUCCESS);
        txn.setRequestId(requestId);
        txn.setPaidAt(now);
        txn.setRawResponse("{\"mock\":true,\"channel\":\"mock\",\"confirmedAt\":\"" + now + "\"}");
        try {
            paymentMapper.insertTransaction(txn);
        } catch (DuplicateKeyException e) {
            // 并发重复确认：唯一键仲裁，回读已成功的交易，返回幂等结果
            PaymentMapper.TransactionRow winner = paymentMapper.selectByRequestId(requestId);
            if (winner == null) {
                throw e;
            }
            log.info("Mock 支付并发幂等 orderNo={} txnId={}", orderNo, winner.getId());
            return toVO(orderMapper.selectOrderById(order.getId()), winner, true);
        }

        int updated = orderMapper.markPaid(order.getId(), now, order.getPayableAmount());
        if (updated == 0) {
            // 行锁已持有却仍 0 行：状态被同事务外的流程改过，保守失败（交易行随事务回滚）
            throw new BizException(ErrorCode.CONFLICT, "订单状态已变化，请刷新后重试");
        }
        orderMapper.updateShopOrderStatus(order.getId(), "paid", null, null);
        writeLog(order.getId());

        log.warn("Mock 支付完成（非真实收款）orderNo={} amount={} provider={}",
                orderNo, order.getPayableAmount(), provider.providerName());
        return toVO(orderMapper.selectOrderById(order.getId()),
                paymentMapper.selectByRequestId(requestId), false);
    }

    private void writeLog(long orderId) {
        OrderMapper.StatusLogRow row = new OrderMapper.StatusLogRow();
        row.setOrderId(orderId);
        row.setFromStatus("unpaid");
        row.setToStatus("paid");
        row.setActorType("system");
        row.setActorId(null);
        row.setNote("Mock 支付确认（非真实收款）");
        orderMapper.insertStatusLog(row);
    }

    private PaymentResultVO toVO(OrderMapper.OrderRow order, PaymentMapper.TransactionRow txn,
                                 boolean idempotent) {
        PaymentResultVO vo = new PaymentResultVO();
        vo.setOrderNo(order.getOrderNo());
        vo.setStatus(order.getStatus());
        vo.setProvider(txn == null ? provider.providerName() : txn.getProvider());
        vo.setRequestId(txn == null ? null : txn.getRequestId());
        vo.setAmount(order.getPayableAmount());
        vo.setPaidAt(txn == null ? order.getPaidAt() : txn.getPaidAt());
        vo.setMock(!provider.deliversRealPayment());
        vo.setIdempotent(idempotent);
        return vo;
    }
}
