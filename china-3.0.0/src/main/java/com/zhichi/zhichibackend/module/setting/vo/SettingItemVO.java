package com.zhichi.zhichibackend.module.setting.vo;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 单个平台参数（含生效值来源）。
 *
 * <p>{@code source} 区分两种事实：
 * <ul>
 *   <li>{@code db}：库里已有该键的覆盖值；</li>
 *   <li>{@code default}：库里还没有，展示的是代码里的出厂默认值（未写入，等管理员真正改过才落库）。</li>
 * </ul>
 * 这样 GET 不会为了"看起来完整"而在读请求里偷偷写库。
 */
@Data
public class SettingItemVO {

    private String key;
    /** trade / settle / audit / risk / notice / ops */
    private String groupCode;
    /** number / boolean / string / enum */
    private String valueType;
    /** 生效值：48 / true / "T+1" / 0.06 */
    private Object value;
    /** db | default */
    private String source;
    private String label;
    private LocalDateTime updatedAt;
    private Long updatedBy;

    /** 数值型范围（前端展示"范围 x–y"用） */
    private BigDecimal min;
    private BigDecimal max;
    /** 枚举型的可选值 */
    private List<String> options;
}
