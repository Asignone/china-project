package com.zhichi.zhichibackend.module.setting.mapper;

import lombok.Data;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 平台参数数据访问（P6 · 平台设置）。
 *
 * <p>对应既有 2 张表（不新增、不改结构）：
 * <ul>
 *   <li>{@code platform_setting}：键值配置，{@code setting_value} 是 JSON，{@code value_type} 决定语义；</li>
 *   <li>{@code platform_setting_audit}：逐键变更留痕（old_value / new_value / actor / created_at）。</li>
 * </ul>
 *
 * <p>SQL 全部在 {@code resources/mapper/PlatformSettingMapper.xml}。
 * {@code setting_value} 读出时统一 {@code CAST(... AS CHAR)}：JDBC 对 JSON 列的返回类型不稳定，
 * 显式转文本后由 Service 用 Jackson 解析，避免"有时是 String 有时是对象"的漂移。
 */
@Mapper
public interface PlatformSettingMapper {

    /** 全量读取（含未在库中的键由 Service 用默认值补齐，不在此处造行）。 */
    List<SettingRow> selectAll();

    SettingRow selectByKey(@Param("settingKey") String settingKey);

    /**
     * 写入或覆盖一个键。
     *
     * <p>{@code setting_value} 传 JSON 文本（{@code 48} / {@code "T+1"} / {@code true}），
     * 由 MySQL 隐式转为 JSON 列；非法 JSON 会在此报错，属于编码错误。
     */
    int upsert(SettingRow row);

    /** 逐键变更留痕（与业务同事务，写失败即回滚，绝不出现"改了但查不到历史"）。 */
    int insertAudit(AuditRow row);

    /** 某键最近的变更历史（倒序）。 */
    List<AuditRow> selectAudit(@Param("settingKey") String settingKey, @Param("limit") int limit);

    @Data
    class SettingRow {
        private String settingKey;
        /** JSON 文本（CAST 后的结果），如 {@code 48} / {@code "T+1"} / {@code true} */
        private String valueJson;
        /** string / number / boolean / json */
        private String valueType;
        /** trade / settle / audit / risk / notice / ops */
        private String groupCode;
        private Long updatedBy;
        private LocalDateTime updatedAt;
    }

    @Data
    class AuditRow {
        private Long id;
        private String settingKey;
        /** 变更前 JSON 文本；首次写入为 null */
        private String oldValue;
        private String newValue;
        private Long actorUserId;
        private LocalDateTime createdAt;
    }
}
