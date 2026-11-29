package com.zhichi.zhichibackend.module.order.vo;

import lombok.Getter;
import lombok.Setter;

import java.util.List;

/**
 * 订单物流视图（P0-1）。
 *
 * <p><b>{@code shipped=false} 不是错误</b>：订单未发货时返回 200 + 空数组，
 * 前端展示"商家尚未发货"。只有"订单不存在/无权查看"才 404。
 * 这样前端不需要用 501/异常去猜业务状态。
 */
@Getter
@Setter
public class LogisticsVO {

    private String orderNo;
    private boolean shipped;
    /** 一个主订单可能拆多个包裹，按店铺分。 */
    private List<ShipmentVO> shipments;
}
