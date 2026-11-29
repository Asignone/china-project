package com.zhichi.zhichibackend.module.order.mapper;

import lombok.Data;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 发货单 / 物流轨迹只读查询（P0-1）。
 *
 * <p><b>表关系是三段</b>：{@code orders.id → shop_orders.order_id → shipment.shop_order_id}。
 * 运单不直接挂主订单，一个主订单拆多个包裹是正常情况，所以按 orderId 查出来一定是列表。
 *
 * <p><b>本 mapper 只有读</b>：轨迹写入属物流服务商接入（ZC-051 专项），
 * 当前阶段绝不"造"轨迹节点。库中没有运单时接口返回空列表，前端展示"商家尚未发货"。
 */
@Mapper
public interface ShipmentMapper {

    /** 某个主订单下的全部运单（含店铺名）。 */
    List<ShipmentRow> selectByOrderId(@Param("orderId") long orderId);

    /** 批量取轨迹（按 shipmentId 分组由服务层完成）。 */
    List<TrackRow> selectTracksByShipmentIds(@Param("shipmentIds") List<Long> shipmentIds);

    @Data
    class ShipmentRow {
        private Long id;
        private Long shopOrderId;
        private Long shopId;
        private String shopName;
        private String carrierCode;
        private String carrierName;
        private String trackingNo;
        private String status;
        private LocalDateTime shippedAt;
        private LocalDateTime signedAt;
        private LocalDateTime createdAt;
    }

    @Data
    class TrackRow {
        private Long id;
        private Long shipmentId;
        private String eventCode;
        private String description;
        private LocalDateTime occurredAt;
    }
}
