package com.zhichi.zhichibackend.module.admin.vo;

import lombok.Data;

import java.time.LocalDateTime;

/**
 * 审计记录（P3 · 审计查询台）。
 *
 * <p>{@code beforeJson}/{@code afterJson} 是<b>写入时已脱敏</b>的 JSON 文本（手机号掩码、
 * 哈希整值打码、地址截断），读侧原样返回，不做二次处理——否则同一份记录在两个出口
 * 可能呈现不同内容，失去"证据"意义。
 *
 * <p>{@code ip}/{@code ua} 保留：追责时必须能回答"从哪台机器、用什么客户端发起的"。
 * 注意当前写入方一律写空串（见 {@code AdminOperationLogger}），这是既有实现口径，不是遗漏。
 */
@Data
public class AdminAuditLogVO {

    private Long id;
    private Long actorUserId;
    /** 操作人对外编号；账号被物理删除时为 null */
    private String actorUserNo;
    private String actorNickname;
    private String action;
    private String targetType;
    private String targetId;
    private String beforeJson;
    private String afterJson;
    private String ip;
    private String ua;
    private LocalDateTime createdAt;
}
