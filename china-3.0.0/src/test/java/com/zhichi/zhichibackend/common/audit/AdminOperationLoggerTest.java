package com.zhichi.zhichibackend.common.audit;

import com.zhichi.zhichibackend.common.auth.Identity;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * T0-7 审计基础设施单测（纯 JUnit，不加载 Spring，不连库）。
 *
 * <p>覆盖 G4 的三条硬判据 + 计数语义：
 * <ol>
 *   <li>两个方法语义与 §5.6 一致，{@code logRequired} 失败能传播；</li>
 *   <li>脱敏：手机号 / HMAC / 地址不落明文；</li>
 *   <li>无 UPDATE/DELETE 审计记录的方法（反射断言 mapper 只声明 insert）。</li>
 * </ol>
 */
class AdminOperationLoggerTest {

    /** 可编程桩：可切换"写成功"与"写失败"。 */
    private static final class StubMapper implements AdminAuditMapper {
        AdminAuditMapper.AuditRow lastRow;
        boolean fail;

        @Override
        public int insert(AuditRow row) {
            if (fail) {
                throw new IllegalStateException("stub: db down");
            }
            lastRow = row;
            return 1;
        }
    }

    /** 匿名 Identity 桩，只实现被测方法需要的部分。 */
    private static final Identity STUB_IDENTITY = new Identity() {
        @Override
        public long id() {
            return 117L;
        }

        @Override
        public String userNo() {
            return "T100003";
        }

        @Override
        public List<String> roles() {
            return List.of("admin", "customer");
        }

        @Override
        public boolean hasRole(String role) {
            return roles().contains(role);
        }

        @Override
        public String jti() {
            return "jti-stub";
        }
    };

    private StubMapper mapper;
    private AdminOperationLogger logger;

    @BeforeEach
    void setUp() {
        mapper = new StubMapper();
        logger = new AdminOperationLogger(mapper, STUB_IDENTITY);
    }

    // ① logRequired 成功：写入并回填 actor 身份
    @Test
    void logRequired_writesRow_withActorFromIdentity() {
        Map<String, Object> after = Map.of("status", "approved");
        logger.logRequired("application.decide", "shop_application", "SQ123", null, after);

        assertNotNull(mapper.lastRow, "logRequired 成功后应写入一行");
        assertEquals(117L, mapper.lastRow.getActorUserId(), "actor 必须来自 Identity.id()");
        assertEquals("application.decide", mapper.lastRow.getAction());
        assertEquals("shop_application", mapper.lastRow.getTargetType());
        assertEquals("SQ123", mapper.lastRow.getTargetId());
        assertNull(mapper.lastRow.getBeforeJson(), "before 传 null 应保持 null");
    }

    // ② logRequired 失败：抛 AuditWriteException，传播（不吞）
    @Test
    void logRequired_propagatesFailure() {
        mapper.fail = true;
        AuditWriteException ex = assertThrows(AuditWriteException.class, () ->
                logger.logRequired("artisan.grant", "user_role", "T100002", null, Map.of("role", "artisan")));
        assertEquals("artisan.grant", ex.getAction());
        assertNotNull(ex.getCause(), "应保留底层原因");
    }

    // ③ logBestEffort 失败：不抛，仅计数 +1
    @Test
    void logBestEffort_swallowsFailure_andCounts() {
        mapper.fail = true;
        logger.logBestEffort("application.submit", "shop_application", "SQ1", null, Map.of("status", "pending"));
        assertEquals(1L, logger.bestEffortFailureCount(), "best-effort 失败应计数");
    }

    // ④ logBestEffort 成功：正常写入且不计数
    @Test
    void logBestEffort_success_writesWithoutCounting() {
        logger.logBestEffort("application.withdraw", "shop_application", "SQ2", Map.of("status", "pending"),
                Map.of("status", "withdrawn"));
        assertNotNull(mapper.lastRow);
        assertEquals(0L, logger.bestEffortFailureCount());
    }

    // ⑤ 脱敏：手机号 / HMAC / 地址 均不落明文，其余字段原样
    @Test
    void maskSensitive_redactsPhoneHashAddress() {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("contactPhone", "13800000004");
        map.put("identityKeyHash", "85ee40ead147fa57253dd96ae0f5a997dc93e26a16b3a135174565ff05c1fb5d");
        map.put("shipAddress", "江西省景德镇市珠山区某某路某某号");
        map.put("status", "approved");

        String json = AdminOperationLogger.maskSensitive(map);

        assertTrue(json.contains("138****0004"), "手机号应掩码为 138****0004");
        assertTrue(json.contains("[REDACTED]"), "HMAC 应整值打码");
        assertTrue(json.contains("江西省景德镇…"), "地址应折叠为前 6 字 + 省略号");
        assertTrue(json.contains("\"approved\""), "非敏感字段应原样保留");
        // 关键：明文不得出现
        assertTrue(!json.contains("13800000004"), "完整手机号不得落明文");
        assertTrue(!json.contains("85ee40ea"), "HMAC 明文片段不得出现");
        assertTrue(!json.contains("珠山区某某路"), "地址后半段不得出现");
    }

    // ⑥ 无 UPDATE/DELETE 审计方法（§6.9.7：禁止提供改/删审计记录的方法）
    @Test
    void mapper_exposesOnlyInsert() {
        for (var m : AdminAuditMapper.class.getDeclaredMethods()) {
            String name = m.getName();
            assertTrue(name.equals("insert"),
                    "审计 mapper 只允许 insert，发现违规方法：" + name);
        }
        assertEquals(1, AdminAuditMapper.class.getDeclaredMethods().length,
                "审计 mapper 应只声明一个方法");
    }
}
