package com.zhichi.zhichibackend.module.setting.dto;

import lombok.Data;

import java.util.Map;

/**
 * 平台参数批量更新入参。
 *
 * <p>一次请求可以改多个键（页面"保存"可能连带改一组），但**要么全成功要么全失败**：
 * 全部校验通过后在同一事务里写，任一失败整体回滚，不出现"改了一半"。
 *
 * <p>只接受 {@link com.zhichi.zhichibackend.module.setting.service.SettingSchema} 声明过的键，
 * 未声明的键直接 400。
 */
@Data
public class SettingUpdateRequest {

    /** key → 新值；值为 JSON 标量（48 / true / "T+1"） */
    private Map<String, Object> updates;
}
