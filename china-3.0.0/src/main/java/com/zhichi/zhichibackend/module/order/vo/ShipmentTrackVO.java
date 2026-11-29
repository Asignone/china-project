package com.zhichi.zhichibackend.module.order.vo;

import lombok.Getter;
import lombok.Setter;

import java.time.LocalDateTime;

/**
 * 物流轨迹节点（P0-1）。
 *
 * <p>{@code status} 直接用承运商事件码（picked_up / in_transit / delivering / signed），
 * 不在后端翻译成中文——文案由前端统一维护，避免两端各有一套话术。
 */
@Getter
@Setter
public class ShipmentTrackVO {

    private LocalDateTime time;
    private String status;
    private String description;
}
