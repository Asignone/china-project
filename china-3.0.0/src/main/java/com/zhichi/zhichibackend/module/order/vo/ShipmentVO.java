package com.zhichi.zhichibackend.module.order.vo;

import lombok.Getter;
import lombok.Setter;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 单个包裹（P0-1）。
 *
 * <p>{@code tracks} 只包含库中真实轨迹；没有接入物流服务商时就是空数组，
 * 不会用"已揽收/运输中"之类模板句伪造进度。
 */
@Getter
@Setter
public class ShipmentVO {

    private String shopId;
    private String shopName;
    private String carrierCode;
    private String carrierName;
    private String trackingNo;
    /** created 已建单 / in_transit 运输中 / signed 已签收 / abnormal 异常 */
    private String status;
    private LocalDateTime shippedAt;
    private LocalDateTime signedAt;
    private List<ShipmentTrackVO> tracks;
}
