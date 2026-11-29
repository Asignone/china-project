package com.zhichi.zhichibackend.module.setting.vo;

import lombok.Data;

import java.util.List;
import java.util.Map;

/**
 * 平台参数快照。
 *
 * <p>两个视角同时给：
 * <ul>
 *   <li>{@code values}：扁平 map（key → 生效值），页面直接拿去渲染；</li>
 *   <li>{@code items}：带分组/类型/范围/来源的明细，用于逐项校验提示与"是否已落库"的展示。</li>
 * </ul>
 */
@Data
public class SettingSnapshotVO {

    private Map<String, Object> values;
    private List<SettingItemVO> items;
    /** 参数总数（含仅存在于代码默认值的键） */
    private int total;
    /** 已落库（source=db）的条数 */
    private int persisted;
}
