package com.zhichi.zhichibackend.module.order.service;

import com.zhichi.zhichibackend.common.api.PageResult;
import com.zhichi.zhichibackend.common.exception.BizException;
import com.zhichi.zhichibackend.module.media.service.MediaUrlResolver;
import com.zhichi.zhichibackend.module.order.dto.OrderListQuery;
import com.zhichi.zhichibackend.module.order.mapper.OrderMapper;
import com.zhichi.zhichibackend.module.order.mapper.ShipmentMapper;
import com.zhichi.zhichibackend.module.order.vo.LogisticsVO;
import com.zhichi.zhichibackend.module.order.vo.OrderItemBriefVO;
import com.zhichi.zhichibackend.module.order.vo.OrderListVO;
import com.zhichi.zhichibackend.module.order.vo.OrderShopBriefVO;
import com.zhichi.zhichibackend.module.order.vo.ShipmentTrackVO;
import com.zhichi.zhichibackend.module.order.vo.ShipmentVO;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 订单读侧（P0-1）：列表 / 详情 / 物流。
 *
 * <p><b>为什么单独一个服务</b>：{@link OrderService} 的每个方法都在事务与锁语义里，
 * 读接口混进去会让"哪些方法会写库"变得不可一眼判断。读侧无事务、无锁，单独放置。
 *
 * <p><b>归属一律在 SQL/服务端判定</b>：不接受请求参数里的 userId；
 * 买家看自己的、卖家看"我是成员店铺"的、管理员看全量。
 * 无权查看统一 404（与 {@code BizException.notFound("订单")} 同口径，不泄露订单是否存在）。
 */
@Service
public class OrderQueryService {

    private final OrderMapper orderMapper;
    private final ShipmentMapper shipmentMapper;
    private final OrderService orderService;
    private final MediaUrlResolver urlResolver;

    public OrderQueryService(OrderMapper orderMapper, ShipmentMapper shipmentMapper,
                             OrderService orderService, MediaUrlResolver urlResolver) {
        this.orderMapper = orderMapper;
        this.shipmentMapper = shipmentMapper;
        this.orderService = orderService;
        this.urlResolver = urlResolver;
    }

    /* ============================================================
     * 列表
     * ============================================================ */

    public PageResult<OrderListVO> list(long actorId, boolean admin, OrderListQuery query) {
        int offset = query.offset();
        int limit = query.getPageSize();

        List<OrderMapper.OrderRow> rows;
        long total;
        if (admin) {
            total = orderMapper.countAll(query.getStatus());
            rows = orderMapper.selectAll(query.getStatus(), offset, limit);
        } else if (query.isSellerView()) {
            total = orderMapper.countForSeller(actorId, query.getStatus());
            rows = orderMapper.selectForSeller(actorId, query.getStatus(), offset, limit);
        } else {
            total = orderMapper.countForBuyer(actorId, query.getStatus());
            rows = orderMapper.selectForBuyer(actorId, query.getStatus(), offset, limit);
        }

        if (rows.isEmpty()) {
            return PageResult.of(Collections.emptyList(), total, query.getPage(), limit);
        }

        List<Long> orderIds = new ArrayList<>(rows.size());
        for (OrderMapper.OrderRow row : rows) {
            orderIds.add(row.getId());
        }
        Map<Long, List<OrderMapper.ItemRow>> itemsByOrder = groupItems(orderIds);
        Map<Long, List<OrderMapper.ShopOrderRow>> shopsByOrder = groupShops(orderIds);

        List<OrderListVO> list = new ArrayList<>(rows.size());
        for (OrderMapper.OrderRow row : rows) {
            list.add(toListVO(row,
                    itemsByOrder.getOrDefault(row.getId(), Collections.emptyList()),
                    shopsByOrder.getOrDefault(row.getId(), Collections.emptyList())));
        }
        return PageResult.of(list, total, query.getPage(), limit);
    }

    /* ============================================================
     * 详情
     * ============================================================ */

    /**
     * 订单详情。
     *
     * <p>返回体与下单/状态流转接口完全一致（同一个 {@link OrderService#toVO}），
     * 避免"下单返回一套字段、详情返回另一套"。
     */
    public com.zhichi.zhichibackend.module.order.vo.OrderVO detail(long actorId, boolean admin,
                                                                   String orderNo) {
        OrderMapper.OrderRow order = requireVisibleOrder(actorId, admin, orderNo);
        return orderService.toVO(order);
    }

    /* ============================================================
     * 物流
     * ============================================================ */

    public LogisticsVO logistics(long actorId, boolean admin, String orderNo) {
        OrderMapper.OrderRow order = requireVisibleOrder(actorId, admin, orderNo);

        LogisticsVO vo = new LogisticsVO();
        vo.setOrderNo(order.getOrderNo());

        List<ShipmentMapper.ShipmentRow> rows = shipmentMapper.selectByOrderId(order.getId());
        if (rows.isEmpty()) {
            // 未发货不是错误：200 + 空列表，前端显示"商家尚未发货"
            vo.setShipped(false);
            vo.setShipments(Collections.emptyList());
            return vo;
        }

        List<Long> ids = new ArrayList<>(rows.size());
        for (ShipmentMapper.ShipmentRow row : rows) {
            ids.add(row.getId());
        }
        Map<Long, List<ShipmentTrackVO>> tracksByShipment = new HashMap<>();
        for (ShipmentMapper.TrackRow track : shipmentMapper.selectTracksByShipmentIds(ids)) {
            ShipmentTrackVO t = new ShipmentTrackVO();
            t.setTime(track.getOccurredAt());
            t.setStatus(nullToEmpty(track.getEventCode()));
            t.setDescription(nullToEmpty(track.getDescription()));
            tracksByShipment.computeIfAbsent(track.getShipmentId(), k -> new ArrayList<>()).add(t);
        }

        List<ShipmentVO> shipments = new ArrayList<>(rows.size());
        for (ShipmentMapper.ShipmentRow row : rows) {
            ShipmentVO s = new ShipmentVO();
            s.setShopId(String.valueOf(row.getShopId()));
            s.setShopName(nullToEmpty(row.getShopName()));
            s.setCarrierCode(nullToEmpty(row.getCarrierCode()));
            s.setCarrierName(nullToEmpty(row.getCarrierName()));
            s.setTrackingNo(nullToEmpty(row.getTrackingNo()));
            s.setStatus(nullToEmpty(row.getStatus()));
            s.setShippedAt(row.getShippedAt());
            s.setSignedAt(row.getSignedAt());
            s.setTracks(tracksByShipment.getOrDefault(row.getId(), Collections.emptyList()));
            shipments.add(s);
        }
        vo.setShipped(true);
        vo.setShipments(shipments);
        return vo;
    }

    /* ============================================================
     * 内部
     * ============================================================ */

    /**
     * 可见性判定：买家本人 / 订单内任一店铺的有效成员 / 管理员。
     * 不满足一律 404。
     */
    private OrderMapper.OrderRow requireVisibleOrder(long actorId, boolean admin, String orderNo) {
        OrderMapper.OrderRow order = orderMapper.selectOrderByNo(orderNo);
        if (order == null) {
            throw BizException.notFound("订单");
        }
        if (admin) {
            return order;
        }
        boolean buyer = order.getBuyerUserId() != null && order.getBuyerUserId() == actorId;
        if (buyer) {
            return order;
        }
        if (orderMapper.countMemberAmongShops(order.getId(), actorId) > 0) {
            return order;
        }
        throw BizException.notFound("订单");
    }

    private Map<Long, List<OrderMapper.ItemRow>> groupItems(List<Long> orderIds) {
        Map<Long, List<OrderMapper.ItemRow>> map = new HashMap<>();
        for (OrderMapper.ItemRow row : orderMapper.selectItemsByOrderIds(orderIds)) {
            map.computeIfAbsent(row.getOrderId(), k -> new ArrayList<>()).add(row);
        }
        return map;
    }

    private Map<Long, List<OrderMapper.ShopOrderRow>> groupShops(List<Long> orderIds) {
        Map<Long, List<OrderMapper.ShopOrderRow>> map = new HashMap<>();
        for (OrderMapper.ShopOrderRow row : orderMapper.selectShopOrdersByOrderIds(orderIds)) {
            map.computeIfAbsent(row.getOrderId(), k -> new ArrayList<>()).add(row);
        }
        return map;
    }

    private OrderListVO toListVO(OrderMapper.OrderRow row,
                                 List<OrderMapper.ItemRow> items,
                                 List<OrderMapper.ShopOrderRow> shops) {
        OrderListVO vo = new OrderListVO();
        vo.setOrderNo(row.getOrderNo());
        vo.setStatus(row.getStatus());
        vo.setItemCount(row.getItemCount());
        vo.setGoodsAmount(OrderPricing.money(row.getGoodsAmount()));
        vo.setCouponDiscountAmount(OrderPricing.money(row.getCouponDiscountAmount()));
        vo.setShippingFee(OrderPricing.money(row.getShippingFee()));
        vo.setPayableAmount(OrderPricing.money(row.getPayableAmount()));
        vo.setPaidAmount(OrderPricing.money(row.getPaidAmount()));
        vo.setRefundedAmount(OrderPricing.money(row.getRefundedAmount()));
        vo.setPayExpireAt(row.getPayExpireAt());
        vo.setCreatedAt(row.getCreatedAt());
        vo.setPaidAt(row.getPaidAt());
        vo.setCompletedAt(row.getCompletedAt());
        vo.setCancelledAt(row.getCancelledAt());

        List<OrderItemBriefVO> itemVOs = new ArrayList<>(items.size());
        for (OrderMapper.ItemRow item : items) {
            OrderItemBriefVO i = new OrderItemBriefVO();
            i.setProductId(item.getProductId() == null ? null : String.valueOf(item.getProductId()));
            i.setTitle(nullToEmpty(item.getTitleSnapshot()));
            // 下单快照存的是 objectKey：读侧统一转成可渲染地址，否则订单卡片缩略图 404
            i.setCover(urlResolver.toUrl(item.getCoverSnapshot()));
            i.setShopName(nullToEmpty(item.getShopNameSnapshot()));
            i.setUnitPrice(OrderPricing.money(item.getUnitPrice()));
            i.setQuantity(item.getQuantity());
            i.setLineAmount(OrderPricing.money(item.getLineAmount()));
            itemVOs.add(i);
        }
        vo.setItems(itemVOs);

        List<OrderShopBriefVO> shopVOs = new ArrayList<>(shops.size());
        for (OrderMapper.ShopOrderRow shop : shops) {
            OrderShopBriefVO s = new OrderShopBriefVO();
            s.setShopId(String.valueOf(shop.getShopId()));
            s.setShopName(nullToEmpty(shop.getShopName()));
            s.setStatus(nullToEmpty(shop.getStatus()));
            s.setPayableAmount(OrderPricing.money(shop.getPayableAmount()));
            shopVOs.add(s);
        }
        vo.setShops(shopVOs);
        return vo;
    }

    private static String nullToEmpty(String value) {
        return value == null ? "" : value;
    }
}
