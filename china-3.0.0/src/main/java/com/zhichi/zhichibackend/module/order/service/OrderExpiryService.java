package com.zhichi.zhichibackend.module.order.service;

import com.zhichi.zhichibackend.common.exception.BizException;
import com.zhichi.zhichibackend.common.exception.ErrorCode;
import com.zhichi.zhichibackend.module.order.mapper.OrderMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;

/**
 * 支付超时惰性关单（W6-4，Q-03）。
 *
 * <p><b>为什么必须是独立事务（REQUIRES_NEW）</b>：
 * 调用方（下单后支付、状态流转、改单）在发现订单过期后，按契约要返回 <b>409</b>。
 * 若关单与"抛 409"在同一个事务里，异常会把关单一起回滚——订单永远停在 unpaid，
 * 而每次调用都只看到"已超时"却没人真正关掉它（W6-4 验收首轮就是这么失败的）。
 * 因此关单必须在自己的事务里先提交，调用方随后再抛错。
 *
 * <p><b>为什么调用方必须在"加锁之前"调用它</b>：
 * 本方法自己要 {@code SELECT ... FOR UPDATE}。若调用方已持有同一行的排他锁，
 * 新事务会等锁直到超时（自死锁）。调用顺序固定为：
 * 非锁定读 → 判过期 → 本方法（独立事务关单）→ 加锁读 → 继续业务。
 *
 * <p><b>副作用</b>：回补库存、回退券（{@code used → unused}）、子单转 cancelled、
 * 以 {@code system} 身份写状态流水。全部与关单同事务，不会出现"关了单但库存没回"。
 */
@Service
public class OrderExpiryService {

    private static final Logger log = LoggerFactory.getLogger(OrderExpiryService.class);

    private final OrderMapper mapper;

    public OrderExpiryService(OrderMapper mapper) {
        this.mapper = mapper;
    }

    /** 是否已过期（仅对 unpaid 有意义）。 */
    public boolean isExpired(OrderMapper.OrderRow order) {
        return order != null
                && "unpaid".equals(order.getStatus())
                && order.getPayExpireAt() != null
                && LocalDateTime.now().isAfter(order.getPayExpireAt());
    }

    /**
     * 若已过期则关闭（独立事务，提交后返回）。
     *
     * @return true = 本次真的关闭了；false = 未过期 / 已被别的请求关掉
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public boolean closeExpired(String orderNo) {
        OrderMapper.OrderRow order = mapper.selectOrderForUpdate(orderNo);
        if (!isExpired(order)) {
            return false;
        }
        LocalDateTime now = LocalDateTime.now();
        if (mapper.updateStatus(order.getId(), "unpaid", "cancelled", null, now, null) == 0) {
            return false;
        }
        mapper.updateShopOrderStatus(order.getId(), "cancelled", null, null);
        releaseStock(order.getId());
        revertCoupon(order.getId());
        OrderMapper.StatusLogRow row = new OrderMapper.StatusLogRow();
        row.setOrderId(order.getId());
        row.setFromStatus("unpaid");
        row.setToStatus("cancelled");
        row.setActorType("system");
        row.setActorId(null);
        row.setNote("支付超时自动关闭");
        mapper.insertStatusLog(row);
        log.info("订单超时关闭 orderNo={} expireAt={}", orderNo, order.getPayExpireAt());
        return true;
    }

    private void releaseStock(long orderId) {
        for (OrderMapper.ItemRow item : mapper.selectItems(orderId)) {
            if (item.getProductId() != null && item.getQuantity() != null) {
                mapper.incrementStock(item.getProductId(), item.getQuantity());
            }
        }
    }

    private void revertCoupon(long orderId) {
        if (mapper.revertCoupon(orderId) > 0) {
            mapper.reverseRedemption(orderId);
        }
    }

    /** 供调用方在"加锁后仍发现过期"的竞态窗口统一报错。 */
    public BizException expiredConflict() {
        return new BizException(ErrorCode.CONFLICT, "订单已超时关闭，无法继续操作");
    }
}
