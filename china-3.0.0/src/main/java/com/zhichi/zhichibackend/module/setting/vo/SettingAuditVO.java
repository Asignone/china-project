package com.zhichi.zhichibackend.module.setting.vo;

import lombok.Data;

import java.time.LocalDateTime;

/**
 * 平台参数变更记录（来自 {@code platform_setting_audit}）。
 */
@Data
public class SettingAuditVO {

    private Long id;
    private String key;
    /** 变更前 JSON 文本；首次写入为 null */
    private String oldValue;
    /** 变更后 JSON 文本 */
    private String newValue;
    private Long actorUserId;
    private LocalDateTime createdAt;
}
