package com.zhichi.zhichibackend.module.content.dto;

import lombok.Data;

/**
 * 活动状态流转入参。
 *
 * <p>目标状态只允许库定义的 4 个值：draft / enrolling / online / ended；
 * 合法边由 Service 的状态机判定，非法转换返回 409。
 */
@Data
public class ActivityStatusRequest {

    private String status;
}
