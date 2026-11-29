package com.zhichi.zhichibackend.module.setting.service;

import tools.jackson.databind.ObjectMapper;
import com.zhichi.zhichibackend.common.audit.AdminOperationLogger;
import com.zhichi.zhichibackend.common.auth.Identity;
import com.zhichi.zhichibackend.common.exception.BizException;
import com.zhichi.zhichibackend.common.exception.ErrorCode;
import com.zhichi.zhichibackend.module.setting.mapper.PlatformSettingMapper;
import com.zhichi.zhichibackend.module.setting.mapper.PlatformSettingMapper.AuditRow;
import com.zhichi.zhichibackend.module.setting.mapper.PlatformSettingMapper.SettingRow;
import com.zhichi.zhichibackend.module.setting.service.SettingSchema.Definition;
import com.zhichi.zhichibackend.module.setting.vo.SettingAuditVO;
import com.zhichi.zhichibackend.module.setting.vo.SettingItemVO;
import com.zhichi.zhichibackend.module.setting.vo.SettingSnapshotVO;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * 平台参数服务（P6 · 平台设置）。
 *
 * <p><b>事实来源</b>：{@code platform_setting} 存"被管理员改过的覆盖值"；
 * 没有覆盖的键用 {@link SettingSchema} 的出厂默认值展示（{@code source=default}），
 * 读接口<b>不写库</b>——不为了"看起来完整"在读路径上偷偷插入 20 多行。
 *
 * <p><b>写入</b>：批量、原子、白名单。任一键非法 → 整批 400，不落半截。
 * 只有值真的变了才写 + 留痕（同值重复保存不产生审计噪声）。
 *
 * <p><b>审计双写</b>：
 * <ol>
 *   <li>{@code platform_setting_audit}：逐键 old/new JSON，与业务同事务，写失败即回滚；</li>
 *   <li>{@code admin_operation_log}：动作 {@code setting.update} / {@code setting.reset}，
 *       按总控计划 §5.6「运营写 → logBestEffort」，失败只记日志不影响业务。</li>
 * </ol>
 */
@Service
public class PlatformSettingService {

    private static final Logger log = LoggerFactory.getLogger(PlatformSettingService.class);

    private static final int AUDIT_DEFAULT_LIMIT = 20;
    private static final int AUDIT_MAX_LIMIT = 100;

    /**
     * JSON 列与本类之间的序列化器。
     *
     * <p>本项目用 Boot 4 自带的 Jackson 3（{@code tools.jackson}），
     * 与 Spring MVC 的 HTTP 序列化保持同一套实现，不再额外引入 Jackson 2。
     * 只处理标量，不注册任何模块。
     */
    private static final ObjectMapper JSON = new ObjectMapper();

    private final PlatformSettingMapper mapper;
    private final AdminOperationLogger auditLogger;
    private final Identity identity;

    public PlatformSettingService(PlatformSettingMapper mapper,
                                  AdminOperationLogger auditLogger,
                                  Identity identity) {
        this.mapper = mapper;
        this.auditLogger = auditLogger;
        this.identity = identity;
    }

    /* ============================================================
     * 读
     * ============================================================ */

    public SettingSnapshotVO snapshot() {
        Map<String, SettingRow> rows = loadRows();
        Map<String, Object> values = new LinkedHashMap<>();
        List<SettingItemVO> items = new ArrayList<>();
        int persisted = 0;

        for (Definition def : SettingSchema.all()) {
            SettingRow row = rows.get(def.key());
            Object value;
            String source;
            if (row != null) {
                value = parse(row.getValueJson(), def);
                source = "db";
                persisted++;
            } else {
                value = def.defaultValue();
                source = "default";
            }
            values.put(def.key(), value);

            SettingItemVO item = new SettingItemVO();
            item.setKey(def.key());
            item.setGroupCode(def.groupCode());
            item.setValueType(typeName(def.type()));
            item.setValue(value);
            item.setSource(source);
            item.setLabel(def.label());
            item.setMin(def.min());
            item.setMax(def.max());
            item.setOptions(def.options());
            if (row != null) {
                item.setUpdatedAt(row.getUpdatedAt());
                item.setUpdatedBy(row.getUpdatedBy());
            }
            items.add(item);
        }

        SettingSnapshotVO vo = new SettingSnapshotVO();
        vo.setValues(values);
        vo.setItems(items);
        vo.setTotal(items.size());
        vo.setPersisted(persisted);
        return vo;
    }

    /** 某键的变更历史（最近 N 条，倒序）。 */
    public List<SettingAuditVO> audit(String key, int limit) {
        if (!SettingSchema.supports(key)) {
            throw BizException.notFound("平台参数");
        }
        int safe = limit <= 0 ? AUDIT_DEFAULT_LIMIT : Math.min(AUDIT_MAX_LIMIT, limit);
        List<SettingAuditVO> out = new ArrayList<>();
        for (AuditRow row : mapper.selectAudit(key, safe)) {
            SettingAuditVO vo = new SettingAuditVO();
            vo.setId(row.getId());
            vo.setKey(row.getSettingKey());
            vo.setOldValue(row.getOldValue());
            vo.setNewValue(row.getNewValue());
            vo.setActorUserId(row.getActorUserId());
            vo.setCreatedAt(row.getCreatedAt());
            out.add(vo);
        }
        return out;
    }

    /* ============================================================
     * 写
     * ============================================================ */

    /**
     * 批量更新：全部校验通过后再写；同值跳过（不产生空审计）。
     *
     * @param updates key → 新值（只接受白名单键）
     */
    @Transactional
    public SettingSnapshotVO update(Map<String, Object> updates) {
        if (updates == null || updates.isEmpty()) {
            throw BizException.invalidParam("没有要保存的平台参数");
        }

        // ① 先整批校验（任何一项不合法都不写库）
        Map<String, Object> normalized = new LinkedHashMap<>();
        for (Map.Entry<String, Object> e : updates.entrySet()) {
            String key = e.getKey() == null ? "" : e.getKey().trim();
            if (!SettingSchema.supports(key)) {
                throw BizException.invalidParam("不支持的平台参数：" + key);
            }
            normalized.put(key, SettingSchema.normalizeAndValidate(key, e.getValue()));
        }

        long actor = identity.id();
        Map<String, SettingRow> rows = loadRows();
        int changed = 0;

        // ② 逐键写：值没变就跳过
        for (Map.Entry<String, Object> e : normalized.entrySet()) {
            String key = e.getKey();
            Object value = e.getValue();
            Definition def = SettingSchema.get(key);
            SettingRow current = rows.get(key);
            Object effective = current == null ? def.defaultValue() : parse(current.getValueJson(), def);
            if (sameValue(effective, value)) {
                continue;
            }

            // 旧值必须在 upsert 之前取出：ORM 返回的对象可能与写入共用同一引用，
            // 先取后写才能保证审计里的 old/new 不被互相污染。
            String oldJson = current == null ? null : current.getValueJson();

            SettingRow row = new SettingRow();
            row.setSettingKey(key);
            row.setValueJson(toJson(value));
            row.setValueType(typeName(def.type()));
            row.setGroupCode(def.groupCode());
            row.setUpdatedBy(actor);
            mapper.upsert(row);
            writeAudit(key, oldJson, row.getValueJson(), actor);
            changed++;
        }

        if (changed > 0) {
            Map<String, Object> after = new LinkedHashMap<>();
            after.put("changed", changed);
            after.put("keys", new ArrayList<>(normalized.keySet()));
            auditLogger.logBestEffort("setting.update", "platform_setting", String.join(",", normalized.keySet()),
                    null, after);
            log.info("平台参数更新 keys={} changed={} by={}", normalized.keySet(), changed, actor);
        }
        return snapshot();
    }

    /**
     * 恢复出厂默认：把每个声明过的键写成默认值（只有值真的不同才写 + 留痕）。
     *
     * <p>不做 DELETE：恢复后每个键在库里都有明确取值，便于排查"当前生效值到底是什么"。
     */
    @Transactional
    public SettingSnapshotVO resetToDefaults() {
        long actor = identity.id();
        Map<String, SettingRow> rows = loadRows();
        int changed = 0;

        for (Definition def : SettingSchema.all()) {
            SettingRow current = rows.get(def.key());
            Object effective = current == null ? def.defaultValue() : parse(current.getValueJson(), def);
            if (sameValue(effective, def.defaultValue())) {
                continue;
            }
            String oldJson = current == null ? null : current.getValueJson();

            SettingRow row = new SettingRow();
            row.setSettingKey(def.key());
            row.setValueJson(toJson(def.defaultValue()));
            row.setValueType(typeName(def.type()));
            row.setGroupCode(def.groupCode());
            row.setUpdatedBy(actor);
            mapper.upsert(row);
            writeAudit(def.key(), oldJson, row.getValueJson(), actor);
            changed++;
        }

        if (changed > 0) {
            Map<String, Object> after = new LinkedHashMap<>();
            after.put("reset", true);
            after.put("changed", changed);
            auditLogger.logBestEffort("setting.reset", "platform_setting", "all", null, after);
            log.info("平台参数恢复默认 changed={} by={}", changed, actor);
        }
        return snapshot();
    }

    /* ============================================================
     * 内部
     * ============================================================ */

    private Map<String, SettingRow> loadRows() {
        Map<String, SettingRow> rows = new LinkedHashMap<>();
        for (SettingRow row : mapper.selectAll()) {
            rows.put(row.getSettingKey(), row);
        }
        return rows;
    }

    /** 逐键留痕（与业务同事务：写失败抛异常 → 整个更新回滚）。 */
    private void writeAudit(String key, String oldJson, String newJson, long actor) {
        AuditRow row = new AuditRow();
        row.setSettingKey(key);
        row.setOldValue(oldJson);
        row.setNewValue(newJson);
        row.setActorUserId(actor);
        mapper.insertAudit(row);
    }

    /** JSON 文本 → Java 值；解析失败时回退默认值并告警（脏数据不应让整个设置页 500）。 */
    private Object parse(String jsonText, Definition def) {
        if (jsonText == null || jsonText.isBlank()) {
            return def.defaultValue();
        }
        try {
            return JSON.readValue(jsonText, Object.class);
        } catch (RuntimeException e) {
            log.warn("平台参数 JSON 解析失败 key={} raw={}，回退默认值", def.key(), jsonText);
            return def.defaultValue();
        }
    }

    private String toJson(Object value) {
        try {
            return JSON.writeValueAsString(value);
        } catch (RuntimeException e) {
            // 只序列化上面 normalize 产出的标量，出现异常属于编码错误
            throw new BizException(ErrorCode.INTERNAL_ERROR, "平台参数序列化失败");
        }
    }

    /** 数值按数值比（48 与 48.0 视为同值），其余按 equals。 */
    private static boolean sameValue(Object a, Object b) {
        if (a instanceof Number na && b instanceof Number nb) {
            return new BigDecimal(na.toString()).compareTo(new BigDecimal(nb.toString())) == 0;
        }
        return Objects.equals(a, b);
    }

    private static String typeName(SettingSchema.ValueType type) {
        return switch (type) {
            case NUMBER -> "number";
            case BOOLEAN -> "boolean";
            case STRING, ENUM -> "string";
        };
    }
}
