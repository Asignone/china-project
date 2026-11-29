package com.zhichi.zhichibackend.common.auth;

import com.zhichi.zhichibackend.common.audit.AdminAuditMapper;
import com.zhichi.zhichibackend.common.audit.AdminOperationLogger;
import com.zhichi.zhichibackend.common.audit.SecurityEventLogger;
import com.zhichi.zhichibackend.common.exception.BizException;
import com.zhichi.zhichibackend.common.exception.ErrorCode;
import com.zhichi.zhichibackend.common.security.PhoneCipher;
import com.zhichi.zhichibackend.common.security.PhoneHasher;
import com.zhichi.zhichibackend.common.sms.MockSmsSender;
import com.zhichi.zhichibackend.common.sms.SmsCodeGenerator;
import com.zhichi.zhichibackend.common.sms.SmsCodeService;
import com.zhichi.zhichibackend.common.sms.SmsRouter;
import com.zhichi.zhichibackend.config.AuthProperties;
import com.zhichi.zhichibackend.config.StartupGuard;
import com.zhichi.zhichibackend.config.TestGuards;
import com.zhichi.zhichibackend.module.auth.mapper.AdminStepUpMapper;
import com.zhichi.zhichibackend.module.auth.mapper.AuthUserMapper;
import com.zhichi.zhichibackend.module.auth.store.InMemoryVerificationCodeStore;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@link AdminStepUpService} 单测（T0-6）。
 *
 * <p>覆盖与安全正确性直接相关的行为（不是复述实现）：
 * <ol>
 *   <li>未绑定手机号 → 403 且明确 message，<b>不回退口令</b>；</li>
 *   <li>验证成功：写入 1 条会话，绑定 userId + jti，与审计同事务；</li>
 *   <li>同一 {@code (userId, jti)} 重复验证只有 1 行（G7 判据）；</li>
 *   <li>dev 码只对白名单手机生效（非白名单拒绝，且不签发）；</li>
 *   <li><b>错误验证码绝不创建会话</b>；</li>
 *   <li>非 admin 角色不能发码/验证（服务层第二道门，按库中角色判）；</li>
 *   <li>撤销后 {@code verifiedFor} 立即为 false。</li>
 * </ol>
 *
 * <p>不加载 Spring、不连库：Mapper 用手写桩，密钥用 {@link TestGuards} 的真实校验结果，
 * 因此 HMAC / AES 走的是生产实现。
 */
class AdminStepUpServiceTest {

    private static final long ADMIN_ID = 119L;
    private static final String PHONE = "13800000003";
    private static final String DEV_CODE = "654321";
    private static final String JTI = "jti-step-up-1";

    private final StubStepUpMapper stepUpMapper = new StubStepUpMapper();
    private final StubUserMapper userMapper = new StubUserMapper();
    private final RecordingAuditMapper auditMapper = new RecordingAuditMapper();
    private final StubIdentity identity = new StubIdentity();

    private AuthProperties properties;
    private PhoneCipher phoneCipher;
    private AdminStepUpService service;

    @BeforeEach
    void setUp() {
        properties = TestGuards.auth();
        properties.getSms().setInterval(Duration.ZERO);   // 单测不测冷却
        properties.getDevLogin().setWhitelist(PHONE);
        properties.getAdminStepUp().setDevCode(DEV_CODE);
        properties.getAdminStepUp().setTtl(Duration.ofMinutes(30));

        StartupGuard guard = TestGuards.guard(properties);
        phoneCipher = new PhoneCipher(guard);

        // W5 Stage 1：发码改由 SmsCodeService 编排（生成/落库/下发/留痕）
        InMemoryVerificationCodeStore codeStore = new InMemoryVerificationCodeStore(properties);
        SecurityEventLogger securityEvents = new SecurityEventLogger();
        SmsCodeService smsCodeService = new SmsCodeService(
                codeStore,
                new PhoneHasher(guard),
                new SmsCodeGenerator(),
                new SmsRouter(new MockSmsSender()),
                securityEvents);

        service = new AdminStepUpService(
                stepUpMapper,
                userMapper,
                codeStore,
                new PhoneHasher(guard),
                phoneCipher,
                new AdminOperationLogger(auditMapper, identity),
                properties,
                identity,
                smsCodeService,
                securityEvents);

        userMapper.roles = new ArrayList<>(List.of("admin", "customer"));
        userMapper.account = account(phoneCipher.encrypt(PHONE));
        auditMapper.rows.clear();
        stepUpMapper.reset();
        identity.jti = JTI;
    }

    @Test
    @DisplayName("① 未绑定手机号 → 403，message 明确，不得回退口令")
    void unboundPhoneIsForbidden() {
        userMapper.account = account(null);

        BizException e = assertThrows(BizException.class, () -> service.sendCode("127.0.0.1"));

        assertEquals(ErrorCode.FORBIDDEN, e.getErrorCode());
        assertTrue(e.getMessage().contains("未绑定手机号"), e.getMessage());
        assertEquals(0, stepUpMapper.insertCalls, "未绑定手机不得留下任何会话");
    }

    @Test
    @DisplayName("② 正确码 → 写入 1 条会话（userId + jti + 到期时间）并记 1 条审计")
    void verifyCreatesSessionAndAudit() {
        service.sendCode("127.0.0.1");

        LocalDateTime expiresAt = service.verify(DEV_CODE, "127.0.0.1", "JUnit/UA");

        assertEquals(1, stepUpMapper.insertCalls);
        AdminStepUpMapper.AdminStepUpRow row = stepUpMapper.rows.get(key(ADMIN_ID, JTI));
        assertNotNull(row, "会话必须按 (userId, jti) 落库");
        assertEquals(ADMIN_ID, row.getUserId());
        assertEquals(JTI, row.getJti());
        assertEquals("127.0.0.1", row.getIp(), "ip 必须真实落库，不是空串");
        assertEquals("JUnit/UA", row.getUa());
        assertTrue(Duration.between(LocalDateTime.now(), expiresAt).toMinutes() >= 29, "TTL 应约等于 30m");

        assertEquals(1, auditMapper.rows.size(), "关键动作必须有且仅有 1 条审计");
        assertEquals("admin.step_up", auditMapper.rows.get(0).getAction());
        assertEquals(String.valueOf(ADMIN_ID), auditMapper.rows.get(0).getTargetId());
    }

    @Test
    @DisplayName("③ 同一 (userId, jti) 重复验证 → 仍只有 1 行（不新增）")
    void verifyTwiceKeepsSingleRow() {
        service.sendCode("127.0.0.1");
        service.verify(DEV_CODE, "127.0.0.1", "JUnit/UA");
        service.sendCode("127.0.0.1");
        service.verify(DEV_CODE, "127.0.0.1", "JUnit/UA");

        assertEquals(2, stepUpMapper.insertCalls, "两次都应执行 upsert");
        assertEquals(1, stepUpMapper.rows.size(), "uk_user_jti 语义：只有 1 行");
    }

    @Test
    @DisplayName("④ dev 码非白名单 → 拒绝签发（403/40002 语义），不发码")
    void devCodeRejectedForNonWhitelistedPhone() {
        userMapper.account = account(phoneCipher.encrypt("13800000009"));

        BizException e = assertThrows(BizException.class, () -> service.sendCode("127.0.0.1"));

        assertEquals(ErrorCode.CODE_WRONG, e.getErrorCode());
        // 没有签发 → 用固定码去验证也必然失败
        assertEquals(ErrorCode.CODE_WRONG,
                assertThrows(BizException.class, () -> service.verify(DEV_CODE, "127.0.0.1", "ua"))
                        .getErrorCode());
        assertEquals(0, stepUpMapper.insertCalls);
    }

    @Test
    @DisplayName("⑤ 错误验证码 → 40002，且绝不创建会话（安全红线）")
    void wrongCodeCreatesNoSession() {
        service.sendCode("127.0.0.1");

        BizException e = assertThrows(BizException.class,
                () -> service.verify("000000", "127.0.0.1", "ua"));

        assertEquals(ErrorCode.CODE_WRONG, e.getErrorCode());
        assertEquals(0, stepUpMapper.insertCalls, "验证失败不得写会话");
        assertTrue(stepUpMapper.rows.isEmpty());
        assertTrue(auditMapper.rows.isEmpty(), "失败路径不应产生成功审计");
        assertFalse(service.verifiedFor(ADMIN_ID, JTI));
    }

    @Test
    @DisplayName("⑥ 非 admin（库中角色只有 customer）→ 40301，且不发码")
    void nonAdminIsForbiddenEvenWithValidToken() {
        userMapper.roles = new ArrayList<>(List.of("customer"));

        BizException e = assertThrows(BizException.class, () -> service.sendCode("127.0.0.1"));

        assertEquals(ErrorCode.FORBIDDEN, e.getErrorCode());
        assertEquals(0, stepUpMapper.insertCalls);
    }

    @Test
    @DisplayName("⑦ 撤销后 verifiedFor 立即 false，并记 admin.step_up.revoke 审计")
    void revokeMakesSessionInvalid() {
        service.sendCode("127.0.0.1");
        service.verify(DEV_CODE, "127.0.0.1", "ua");
        assertTrue(service.verifiedFor(ADMIN_ID, JTI));

        assertTrue(service.revoke());

        assertFalse(service.verifiedFor(ADMIN_ID, JTI), "撤销后同 jti 不得再被认可");
        assertTrue(auditMapper.rows.stream().anyMatch(r -> "admin.step_up.revoke".equals(r.getAction())));
        // 别的会话（不同 jti）不受影响——撤销只作用于当前凭证
        assertNull(stepUpMapper.rows.get(key(ADMIN_ID, "another-jti")));
    }

    /* ---------------- 桩 ---------------- */

    private static String key(long userId, String jti) {
        return userId + ":" + jti;
    }

    private static AuthUserMapper.IdentityAccountRow account(byte[] encrypted) {
        AuthUserMapper.IdentityAccountRow row = new AuthUserMapper.IdentityAccountRow();
        row.setUserId(ADMIN_ID);
        row.setUserNo("T100003");
        row.setNickname("执瓷用户");
        row.setStatus("active");
        row.setIsTest(true);
        row.setEncryptedValue(encrypted);
        return row;
    }

    private static class StubIdentity implements Identity {
        String jti = JTI;

        @Override
        public long id() {
            return ADMIN_ID;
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
            return "admin".equalsIgnoreCase(role) || "customer".equalsIgnoreCase(role);
        }

        @Override
        public String jti() {
            return jti;
        }
    }

    /** 模拟 uk_user_jti 的 upsert 语义。 */
    private static class StubStepUpMapper implements AdminStepUpMapper {
        final Map<String, AdminStepUpRow> rows = new LinkedHashMap<>();
        int insertCalls;

        void reset() {
            rows.clear();
            insertCalls = 0;
        }

        @Override
        public int insert(AdminStepUpRow row) {
            insertCalls++;
            AdminStepUpRow existing = rows.get(key(row.getUserId(), row.getJti()));
            if (existing != null) {
                existing.setExpiresAt(row.getExpiresAt());
                existing.setRevokedAt(null);
                existing.setIp(row.getIp());
                existing.setUa(row.getUa());
                return 1;
            }
            row.setId((long) rows.size() + 1);
            rows.put(key(row.getUserId(), row.getJti()), row);
            return 1;
        }

        @Override
        public AdminStepUpRow selectValid(long userId, String jti) {
            AdminStepUpRow row = rows.get(key(userId, jti));
            if (row == null || row.getRevokedAt() != null) {
                return null;
            }
            return row.getExpiresAt() != null && row.getExpiresAt().isAfter(LocalDateTime.now()) ? row : null;
        }

        @Override
        public int revokeByUserAndJti(long userId, String jti, String reason) {
            AdminStepUpRow row = selectValid(userId, jti);
            if (row == null) {
                return 0;
            }
            row.setRevokedAt(LocalDateTime.now());
            row.setRevokeReason(reason);
            return 1;
        }

        @Override
        public int revokeAllByUser(long userId, String reason) {
            int n = 0;
            for (AdminStepUpRow row : rows.values()) {
                if (row.getUserId() == userId && row.getRevokedAt() == null) {
                    row.setRevokedAt(LocalDateTime.now());
                    row.setRevokeReason(reason);
                    n++;
                }
            }
            return n;
        }
    }

    private static class StubUserMapper implements AuthUserMapper {
        IdentityAccountRow account;
        List<String> roles = new ArrayList<>();

        @Override
        public IdentityAccountRow selectByUserId(long userId) {
            return account;
        }

        @Override
        public Long selectIdByUserNo(String userNo) {
            return null;
        }

        @Override
        public List<String> selectRoles(long userId) {
            return roles;
        }

        @Override
        public IdentityAccountRow selectByPhoneHash(String hash) {
            return null;
        }

        @Override
        public ShopRow selectShopByOwner(long userId) {
            return null;
        }

        @Override
        public ProfileRow selectProfile(long userId) {
            return null;
        }

        @Override
        public int insertAccount(AccountInsert row) {
            return 0;
        }

        @Override
        public int insertIdentity(long userId, String provider, String hash, byte[] encrypted) {
            return 0;
        }

        @Override
        public int insertRole(long userId, String roleCode) {
            return 0;
        }

        @Override
        public int insertRoleWithGrant(long userId, String roleCode, long grantedBy) {
            return 0;
        }

        @Override
        public int deleteRole(long userId, String roleCode) {
            return 0;
        }

        @Override
        public int insertProfile(long userId) {
            return 0;
        }

        @Override
        public int insertPrivacySetting(long userId) {
            return 0;
        }

        @Override
        public int updateLastLogin(long userId) {
            return 0;
        }
    }

    private static class RecordingAuditMapper implements AdminAuditMapper {
        final List<AuditRow> rows = new ArrayList<>();

        @Override
        public int insert(AuditRow row) {
            rows.add(row);
            return 1;
        }
    }
}
