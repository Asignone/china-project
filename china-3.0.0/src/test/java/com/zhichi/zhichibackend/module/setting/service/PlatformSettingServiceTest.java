package com.zhichi.zhichibackend.module.setting.service;

import com.zhichi.zhichibackend.common.audit.AdminAuditMapper;
import com.zhichi.zhichibackend.common.audit.AdminOperationLogger;
import com.zhichi.zhichibackend.common.auth.Identity;
import com.zhichi.zhichibackend.common.exception.BizException;
import com.zhichi.zhichibackend.common.exception.ErrorCode;
import com.zhichi.zhichibackend.module.setting.mapper.PlatformSettingMapper;
import com.zhichi.zhichibackend.module.setting.mapper.PlatformSettingMapper.AuditRow;
import com.zhichi.zhichibackend.module.setting.mapper.PlatformSettingMapper.SettingRow;
import com.zhichi.zhichibackend.module.setting.vo.SettingSnapshotVO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@link PlatformSettingService} 单测（P6 · 平台设置，纯 JUnit，不加载 Spring、不连库）。
 *
 * <p>覆盖五类正确性：
 * <ol>
 *   <li>读：库里没有的键用默认值补齐（source=default），且读不写库；</li>
 *   <li>白名单：未声明的键 400，不会把配置表变成任意键黑洞；</li>
 *   <li>校验：越界 / 非整数 / 枚举非法 / 布尔类型错 全部 400；</li>
 *   <li>原子性：一批里有一项非法，整批不写（不能"改了一半"）；</li>
 *   <li>留痕：只有值真的变了才写 + 记审计；恢复默认不覆盖未改动的键。</li>
 * </ol>
 */
class PlatformSettingServiceTest {

    private static final long ADMIN = 300L;

    private StubMapper mapper;
    private PlatformSettingService service;

    @BeforeEach
    void setUp() {
        mapper = new StubMapper();
        service = new PlatformSettingService(mapper,
                new AdminOperationLogger(new NoopAuditMapper(), identity()), identity());
    }

    @Test
    void snapshot_fillsDefaultsWithoutWriting() {
        SettingSnapshotVO vo = service.snapshot();

        assertEquals(SettingSchema.all().size(), vo.getTotal(), "应覆盖全部声明键");
        assertEquals(0, vo.getPersisted(), "库里没有覆盖值时 persisted=0");
        assertEquals(48, vo.getValues().get("ship_limit"), "发货时限默认 48");
        assertEquals("T+1", vo.getValues().get("settle_cycle"));
        assertEquals(0, mapper.upsertCalls, "读接口不得写库");
        assertEquals(0, mapper.audits.size(), "读接口不得产生审计");
    }

    @Test
    void snapshot_readsDbOverride() {
        mapper.seed("ship_limit", "72", "number", "trade");

        SettingSnapshotVO vo = service.snapshot();
        assertEquals(72, ((Number) vo.getValues().get("ship_limit")).intValue());
        assertEquals(1, vo.getPersisted());
    }

    @Test
    void update_rejectsUnknownKey() {
        Map<String, Object> updates = new LinkedHashMap<>();
        updates.put("ship_limit", 60);
        updates.put("some_unknown_key", 1);

        BizException e = assertThrows(BizException.class, () -> service.update(updates));
        assertEquals(ErrorCode.INVALID_PARAM, e.getErrorCode());
        assertEquals(0, mapper.upsertCalls, "整批校验失败时不得写库");
    }

    @Test
    void update_rejectsOutOfRangeAndWrongType() {
        assertInvalid(Map.of("ship_limit", 721), "上限 720");
        assertInvalid(Map.of("ship_limit", 0), "下限 1");
        assertInvalid(Map.of("ship_limit", 48.5), "整数约束");
        assertInvalid(Map.of("reaudit_days", 29), "年审周期下限 30");
        assertInvalid(Map.of("notice_scope", "shops"), "枚举必须用库取值");
        assertInvalid(Map.of("support_refund_only", "true"), "布尔不接受字符串");
        assertInvalid(Map.of("platform_fee_rate", 0.31), "佣金比率上限 0.3");
    }

    @Test
    void update_isAtomic() {
        Map<String, Object> updates = new LinkedHashMap<>();
        updates.put("ship_limit", 60);
        updates.put("auto_confirm_days", 999);

        assertThrows(BizException.class, () -> service.update(updates));
        assertEquals(0, mapper.upsertCalls, "一项非法 → 整批不写");
        assertEquals(0, mapper.audits.size());
    }

    @Test
    void update_skipsUnchangedValue() {
        mapper.seed("ship_limit", "48", "number", "trade");

        Map<String, Object> updates = new LinkedHashMap<>();
        updates.put("ship_limit", 48);

        service.update(updates);
        assertEquals(0, mapper.upsertCalls, "同值保存不写库");
        assertEquals(0, mapper.audits.size(), "同值保存不产生审计噪声");
    }

    @Test
    void update_writesAndAudits() {
        mapper.seed("ship_limit", "48", "number", "trade");

        Map<String, Object> updates = new LinkedHashMap<>();
        updates.put("ship_limit", 72);

        SettingSnapshotVO vo = service.update(updates);

        assertEquals(1, mapper.upsertCalls);
        assertEquals("72", mapper.rows.get("ship_limit").getValueJson());
        assertEquals(ADMIN, mapper.rows.get("ship_limit").getUpdatedBy(), "最后修改人取服务端身份");
        assertEquals(1, mapper.audits.size(), "逐键留痕");
        AuditRow audit = mapper.audits.get(0);
        assertEquals("ship_limit", audit.getSettingKey());
        assertEquals("48", audit.getOldValue());
        assertEquals("72", audit.getNewValue());
        assertEquals(72, ((Number) vo.getValues().get("ship_limit")).intValue());
    }

    @Test
    void reset_onlyTouchesChangedKeys_andKeepsCommissionAtSeedValue() {
        // 库里是"已改过"的状态：发货时限被改成 100，佣金保持出厂的 0.06
        mapper.seed("ship_limit", "100", "number", "trade");
        mapper.seed("platform_fee_rate", "0.06", "number", "settle");

        service.resetToDefaults();

        assertEquals(1, mapper.upsertCalls, "只写回被改动的那一个键");
        assertEquals("48", mapper.rows.get("ship_limit").getValueJson());
        assertEquals("0.06", mapper.rows.get("platform_fee_rate").getValueJson(),
                "佣金默认值必须等于库里既有配置，恢复默认不能把 6% 悄悄改成 0");
    }

    @Test
    void audit_unknownKey_isNotFound() {
        BizException e = assertThrows(BizException.class, () -> service.audit("nope", 20));
        assertEquals(ErrorCode.NOT_FOUND, e.getErrorCode());
    }

    @Test
    void audit_returnsHistoryDesc() {
        mapper.seed("ship_limit", "48", "number", "trade");
        service.update(Map.of("ship_limit", 72));
        service.update(Map.of("ship_limit", 96));

        var list = service.audit("ship_limit", 20);
        assertEquals(2, list.size());
        assertEquals("96", list.get(0).getNewValue(), "最新一条在前");
        assertNotNull(list.get(0).getCreatedAt());
    }

    private void assertInvalid(Map<String, Object> updates, String why) {
        BizException e = assertThrows(BizException.class, () -> service.update(updates), why);
        assertEquals(ErrorCode.INVALID_PARAM, e.getErrorCode(), why);
        assertTrue(mapper.upsertCalls == 0, "非法入参不得写库：" + why);
    }

    /* ---------------- 夹具 ---------------- */

    private static Identity identity() {
        return new Identity() {
            @Override
            public long id() {
                return ADMIN;
            }

            @Override
            public String userNo() {
                return "A_ADMIN_0001";
            }

            @Override
            public List<String> roles() {
                return List.of("admin");
            }

            @Override
            public boolean hasRole(String role) {
                return "admin".equalsIgnoreCase(role);
            }

            @Override
            public String jti() {
                return "jti-test";
            }
        };
    }

    private static class NoopAuditMapper implements AdminAuditMapper {
        @Override
        public int insert(AuditRow row) {
            return 1;
        }
    }

    /** 内存桩：还原表语义（主键唯一、upsert、留痕顺序）。 */
    private static class StubMapper implements PlatformSettingMapper {

        final Map<String, SettingRow> rows = new LinkedHashMap<>();
        final List<AuditRow> audits = new ArrayList<>();
        int upsertCalls = 0;

        void seed(String key, String json, String valueType, String group) {
            SettingRow row = new SettingRow();
            row.setSettingKey(key);
            row.setValueJson(json);
            row.setValueType(valueType);
            row.setGroupCode(group);
            row.setUpdatedAt(LocalDateTime.now());
            rows.put(key, row);
        }

        @Override
        public List<SettingRow> selectAll() {
            return new ArrayList<>(rows.values());
        }

        @Override
        public SettingRow selectByKey(String settingKey) {
            return rows.get(settingKey);
        }

        @Override
        public int upsert(SettingRow row) {
            upsertCalls++;
            SettingRow cur = rows.get(row.getSettingKey());
            if (cur == null) {
                cur = new SettingRow();
                cur.setSettingKey(row.getSettingKey());
                rows.put(row.getSettingKey(), cur);
            }
            cur.setValueJson(row.getValueJson());
            cur.setValueType(row.getValueType());
            cur.setGroupCode(row.getGroupCode());
            cur.setUpdatedBy(row.getUpdatedBy());
            cur.setUpdatedAt(LocalDateTime.now());
            return 1;
        }

        @Override
        public int insertAudit(AuditRow row) {
            row.setId((long) (audits.size() + 1));
            row.setCreatedAt(LocalDateTime.now());
            audits.add(row);
            return 1;
        }

        @Override
        public List<AuditRow> selectAudit(String settingKey, int limit) {
            List<AuditRow> out = new ArrayList<>();
            for (int i = audits.size() - 1; i >= 0 && out.size() < limit; i--) {
                if (settingKey.equals(audits.get(i).getSettingKey())) {
                    out.add(audits.get(i));
                }
            }
            return out;
        }
    }
}
