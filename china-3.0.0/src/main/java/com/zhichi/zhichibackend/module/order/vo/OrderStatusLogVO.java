package com.zhichi.zhichibackend.module.order.vo;

import lombok.Getter;
import lombok.Setter;

import java.time.LocalDateTime;

/** 订单状态流水视图（W6-4）：只读回放，不提供写接口。 */
@Getter
@Setter
public class OrderStatusLogVO {

    private String fromStatus;
    private String toStatus;
    /** buyer / seller / admin / system */
    private String actorType;
    private String actorId;
    private String note;
    private LocalDateTime createdAt;
}
