package com.zhichi.zhichibackend.module.auth.service;

import com.nimbusds.jwt.SignedJWT;
import com.zhichi.zhichibackend.common.audit.AdminAuditMapper;
import com.zhichi.zhichibackend.common.audit.AdminOperationLogger;
import com.zhichi.zhichibackend.common.audit.SecurityEventLogger;
import com.zhichi.zhichibackend.common.auth.AdminStepUpService;
import com.zhichi.zhichibackend.common.auth.Identity;
import com.zhichi.zhichibackend.common.auth.JwtIssuer;
import com.zhichi.zhichibackend.common.exception.BizException;
import com.zhichi.zhichibackend.common.exception.ErrorCode;
import com.zhichi.zhichibackend.common.security.PhoneCipher;
import com.zhichi.zhichibackend.common.security.PhoneHasher;
import com.zhichi.zhichibackend.common.sms.MockSmsSender;
import com.zhichi.zhichibackend.common.sms.SmsCodeGenerator;
import com.zhichi.zhichibackend.common.sms.SmsCodeService;
import com.zhichi.zhichibackend.common.sms.SmsMessage;
import com.zhichi.zhichibackend.common.sms.SmsRouter;
import com.zhichi.zhichibackend.common.sms.SmsSender;
import com.zhichi.zhichibackend.config.AuthProperties;
import com.zhichi.zhichibackend.config.StartupGuard;
import com.zhichi.zhichibackend.config.TestGuards;
import com.zhichi.zhichibackend.module.auth.dto.LoginRequest;
import com.zhichi.zhichibackend.module.auth.dto.SmsCodeRequest;
import com.zhichi.zhichibackend.module.auth.mapper.AdminStepUpMapper;
import com.zhichi.zhichibackend.module.auth.mapper.AuthUserMapper;
import com.zhichi.zhichibackend.module.auth.mapper.UserNoSeqMapper;
import com.zhichi.zhichibackend.module.auth.store.InMemoryVerificationCodeStore;
import com.zhichi.zhichibackend.module.auth.store.VerificationCodeStore;
import com.zhichi.zhichibackend.module.auth.vo.LoginVO;
import com.zhichi.zhichibackend.module.auth.vo.SmsCodeVO;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 账号准入与建号语义（W5 Stage 1 / S1-3）。
 *
 * <p><b>本测试存在的理由</b>：{@code is_test} 是本项目区分"测试数据"与"真实数据"的唯一标记，
 * C 端可见性（{@code s.is_test=0} 硬过滤）与 JWT 的 {@code tst} claim 都依赖它。
 * 因此这里逐条钉死两个通道的相反语义：开发固定码通道建测试号、短信通道建正式号。
 *
 * <p>单一环境配置体系（W8）：不再区分 dev/prod。通道差异完全由 {@code DEV_LOGIN_ENABLED}
 * 开关决定——固定码通道开启时走测试号，关闭时走短信通道（正式号）。
 *
 * <p>覆盖矩阵（对应 S1-3 要求的场景）：
 * <table border="1">
 *   <tr><th>场景</th><th>通道</th><th>库中 is_test</th><th>期望</th></tr>
 *   <tr><td>真实账号正常登录</td><td>短信</td><td>0</td><td>成功，tst=false</td></tr>
 *   <tr><td>测试账号正常登录</td><td>开发固定码</td><td>1</td><td>成功，tst=true</td></tr>
 *   <tr><td>短信新注册</td><td>短信</td><td>新建</td><td>落库 is_test=0</td></tr>
 *   <tr><td>隔离：开发码碰真实账号</td><td>开发固定码</td><td>0</td><td>40304</td></tr>
 *   <tr><td>历史账号兼容</td><td>短信</td><td>0（存量）</td><td>可登录、不改库</td></tr>
 * </table>
 *
 * <p>不加载 Spring、不连库：Mapper 用手写桩，但 {@code AccountRegistrar} 走<b>真实实现</b>，
 * 因此断言的是"实际传给 SQL 的 is_test 值"，不是桩里的常量。
 */
class AuthServiceAdmissionTest {

    private static final long USER_ID = 1001L;
    private static final String PHONE = "13800000003";
    private static final String DEV_CODE = "123456";
    private static final String LOGIN_CODE = "246810";
    private static final String IP = "127.0.0.1";

    @Test
    @DisplayName("① 真实账号 + 短信通道 → 登录成功，JWT tst=false")
    void realAccountLogsInViaSms() throws Exception {
        Harness h = Harness.create(false);
        h.userMapper.account = h.account(false);
        h.issueLoginCode(LOGIN_CODE);

        LoginVO vo = h.service.login(new LoginRequest(PHONE, LOGIN_CODE), IP);

        assertNotNull(vo.getToken());
        assertFalse(claimTst(vo.getToken()), "真实账号的 tst 必须为 false");
        assertFalse(vo.getIsNew());
        assertEquals(0, h.userMapper.insertedAccounts.size(), "已存在账号不得再次建号");
    }

    @Test
    @DisplayName("② 测试账号 + 开发固定码通道 → 登录成功，JWT tst=true")
    void testAccountLogsInViaDevFixedCode() throws Exception {
        Harness h = Harness.create(true);
        h.userMapper.account = h.account(true);
        h.issueLoginCode(DEV_CODE);

        LoginVO vo = h.service.login(new LoginRequest(PHONE, DEV_CODE), IP);

        assertTrue(claimTst(vo.getToken()), "测试账号的 tst 必须为 true");
    }

    @Test
    @DisplayName("③ 短信通道新注册 → 落库 is_test=0（不是测试号）")
    void smsRegistrationCreatesRealAccount() throws Exception {
        Harness h = Harness.create(false);
        h.userMapper.account = null;
        h.issueLoginCode(LOGIN_CODE);

        LoginVO vo = h.service.login(new LoginRequest(PHONE, LOGIN_CODE), IP);

        assertTrue(vo.getIsNew());
        assertEquals(1, h.userMapper.insertedAccounts.size(), "应恰好建号一次");
        assertEquals(Boolean.FALSE, h.userMapper.insertedAccounts.get(0).getIsTest(),
                "短信通道登录建的号必须是正式号（is_test=0）");
        assertFalse(claimTst(vo.getToken()), "新建正式账号的 tst 必须为 false");
    }

    @Test
    @DisplayName("④ 开发固定码通道新注册 → 落库 is_test=1（测试号）")
    void devRegistrationCreatesTestAccount() {
        Harness h = Harness.create(true);
        h.userMapper.account = null;
        h.issueLoginCode(DEV_CODE);

        h.service.login(new LoginRequest(PHONE, DEV_CODE), IP);

        assertEquals(Boolean.TRUE, h.userMapper.insertedAccounts.get(0).getIsTest(),
                "开发固定码建的号必须是测试号（is_test=1）");
    }

    @Test
    @DisplayName("⑤ 隔离：开发固定码碰真实账号 → 40304，绝不登录")
    void devFixedCodeCannotLoginRealAccount() {
        Harness h = Harness.create(true);
        h.userMapper.account = h.account(false);
        h.issueLoginCode(DEV_CODE);

        BizException e = assertThrows(BizException.class,
                () -> h.service.login(new LoginRequest(PHONE, DEV_CODE), IP));

        assertEquals(ErrorCode.REAL_ACCOUNT_DENIED, e.getErrorCode());
    }

    @Test
    @DisplayName("⑥ 历史账号兼容：存量正式账号（含手机号密文）在短信通道可正常登录")
    void legacyRealAccountStillWorks() {
        Harness h = Harness.create(false);
        h.userMapper.account = h.account(false);   // 模拟存量：is_test=0 + 密文齐全
        h.issueLoginCode(LOGIN_CODE);

        LoginVO vo = h.service.login(new LoginRequest(PHONE, LOGIN_CODE), IP);

        assertEquals(PHONE, h.userMapper.account.getEncryptedValue() == null ? null
                : h.phoneCipher.decrypt(h.userMapper.account.getEncryptedValue()));
        assertEquals(USER_ID, vo.getUser().getId());
        assertEquals(0, h.userMapper.insertedAccounts.size(), "存量账号不得被改建");
    }

    @Test
    @DisplayName("⑦ 禁用账号：两个通道都 40105（状态判定不可被通道绕过）")
    void disabledAccountRejectedInBothChannels() {
        Harness dev = Harness.create(true);
        dev.userMapper.account = dev.account(true);
        dev.userMapper.account.setStatus("disabled");
        dev.issueLoginCode(DEV_CODE);
        assertEquals(ErrorCode.ACCOUNT_DISABLED, assertThrows(BizException.class,
                () -> dev.service.login(new LoginRequest(PHONE, DEV_CODE), IP)).getErrorCode());

        Harness sms = Harness.create(false);
        sms.userMapper.account = sms.account(false);
        sms.userMapper.account.setStatus("disabled");
        sms.issueLoginCode(LOGIN_CODE);
        assertEquals(ErrorCode.ACCOUNT_DISABLED, assertThrows(BizException.class,
                () -> sms.service.login(new LoginRequest(PHONE, LOGIN_CODE), IP)).getErrorCode());
    }

    @Test
    @DisplayName("⑧ C 端可见性开关（tst claim）与库中 is_test 始终一致")
    void tstClaimMirrorsDatabase() throws Exception {
        // C 端查询按 shop.is_test=0 过滤，账号侧则由 tst claim 标记；
        // 两者同源，这条断言防止有人"只改一边"。
        Harness test = Harness.create(true);
        test.userMapper.account = test.account(true);
        test.issueLoginCode(DEV_CODE);
        assertTrue(claimTst(test.service.login(new LoginRequest(PHONE, DEV_CODE), IP).getToken()));

        Harness real = Harness.create(false);
        real.userMapper.account = real.account(false);
        real.issueLoginCode(LOGIN_CODE);
        assertFalse(claimTst(real.service.login(new LoginRequest(PHONE, LOGIN_CODE), IP).getToken()));
    }

    @Test
    @DisplayName("⑨ devCode 回显：mock（未真实送达）回显；真实通道不回显")
    void devCodeEchoDependsOnDelivery() {
        Harness mock = Harness.create(false);
        SmsCodeVO mockVo = mock.service.sendCode(new SmsCodeRequest(PHONE), IP);
        assertNotNull(mockVo.getDevCode(), "mock（未真实送达）通道应回显，便于联调");
        assertTrue(mockVo.getDevCode().matches("\\d{6}"));

        // 真实送达通道不回显
        Harness real = Harness.create(false, true);
        SmsCodeVO realVo = real.service.sendCode(new SmsCodeRequest(PHONE), IP);
        assertNull(realVo.getDevCode(), "真实送达通道绝不回显验证码");
        assertEquals(300, realVo.getTtl());
    }

    @Test
    @DisplayName("⑩ 开发固定码通道仍要求白名单（非白名单 → 40303）")
    void devChannelStillRequiresWhitelist() {
        Harness h = Harness.create(true);

        BizException e = assertThrows(BizException.class,
                () -> h.service.sendCode(new SmsCodeRequest("13900000009"), IP));

        assertEquals(ErrorCode.PHONE_NOT_ALLOWED, e.getErrorCode());
    }

    // ------------------------------------------------------------------ 夹具

    private static boolean claimTst(String token) throws Exception {
        return SignedJWT.parse(token).getJWTClaimsSet().getBooleanClaim("tst");
    }

    /** 一次性搭好一条登录链路（真实 Service + 真实建号 + 桩 Mapper）。 */
    private static final class Harness {
        final AuthProperties props = new AuthProperties();
        final StubUserMapper userMapper = new StubUserMapper();
        final InMemoryVerificationCodeStore codeStore;
        final PhoneHasher hasher;
        final PhoneCipher phoneCipher;
        final AuthService service;

        private Harness(boolean devFixed, boolean realDelivery) {
            props.getJwt().setSecret(TestGuards.JWT_SECRET_B64);
            props.getJwt().setTtl(Duration.ofHours(2));
            props.getSms().setInterval(Duration.ZERO);
            if (devFixed) {
                props.getDevLogin().setEnabled(true);
                props.getDevLogin().setCode(DEV_CODE);
                props.getDevLogin().setWhitelist(PHONE);
                props.getAdminStepUp().setDevCode("654321");
            }

            StartupGuard guard = TestGuards.guard(props);
            hasher = new PhoneHasher(guard);
            phoneCipher = new PhoneCipher(guard);
            codeStore = new InMemoryVerificationCodeStore(props);

            SecurityEventLogger events = new SecurityEventLogger();
            // 默认用 Mock（未真实送达）；realDelivery=true 时用"能真实送达"的桩通道，
            // 用于验证"真实送达不回显验证码"的回显语义。
            SmsSender sender = realDelivery ? new DeliveringSender() : new MockSmsSender();
            SmsCodeService smsCodeService = new SmsCodeService(
                    codeStore, hasher, new SmsCodeGenerator(),
                    new SmsRouter(sender), events);

            StubIdentity identity = new StubIdentity();
            AdminStepUpService stepUp = new AdminStepUpService(
                    new StubStepUpMapper(),
                    userMapper,
                    codeStore,
                    hasher,
                    phoneCipher,
                    new AdminOperationLogger(new StubAuditMapper(), identity),
                    props,
                    identity,
                    smsCodeService,
                    events);

            service = new AuthService(
                    new DevLoginGuard(props),
                    codeStore,
                    hasher,
                    phoneCipher,
                    userMapper,
                    new AccountRegistrar(userMapper, new UserNoGenerator(new StubSeqMapper())),
                    new JwtIssuer(guard, props),
                    stepUp,
                    smsCodeService,
                    events);
        }

        static Harness create(boolean devFixed) {
            return new Harness(devFixed, false);
        }

        static Harness create(boolean devFixed, boolean realDelivery) {
            return new Harness(devFixed, realDelivery);
        }

        void issueLoginCode(String code) {
            codeStore.issue(VerificationCodeStore.SCENE_LOGIN, hasher.hash(PHONE), IP, code);
        }

        AuthUserMapper.IdentityAccountRow account(boolean isTest) {
            AuthUserMapper.IdentityAccountRow row = new AuthUserMapper.IdentityAccountRow();
            row.setUserId(USER_ID);
            row.setUserNo("T100001");
            row.setNickname("执瓷用户");
            row.setStatus("active");
            row.setIsTest(isTest);
            row.setEncryptedValue(phoneCipher.encrypt(PHONE));
            return row;
        }
    }

    /* ---------------- 桩 ---------------- */

    private static class StubUserMapper implements AuthUserMapper {
        IdentityAccountRow account;
        final List<AccountInsert> insertedAccounts = new ArrayList<>();
        long nextId = USER_ID;

        @Override
        public IdentityAccountRow selectByPhoneHash(String hash) {
            return account;
        }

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
            return List.of("customer");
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
            row.setId(nextId++);         // 模拟 useGeneratedKeys 回填
            insertedAccounts.add(row);
            return 1;
        }

        @Override
        public int insertIdentity(long userId, String provider, String hash, byte[] encrypted) {
            return 1;
        }

        @Override
        public int insertRole(long userId, String roleCode) {
            return 1;
        }

        @Override
        public int insertRoleWithGrant(long userId, String roleCode, long grantedBy) {
            return 1;
        }

        @Override
        public int deleteRole(long userId, String roleCode) {
            return 1;
        }

        @Override
        public int insertProfile(long userId) {
            return 1;
        }

        @Override
        public int insertPrivacySetting(long userId) {
            return 1;
        }

        @Override
        public int updateLastLogin(long userId) {
            return 1;
        }
    }

    private static class StubSeqMapper implements UserNoSeqMapper {
        private long value = 100_000L;

        @Override
        public int insertEmpty() {
            value++;
            return 1;
        }

        @Override
        public long lastInsertId() {
            return value;
        }
    }

    /** 能真实送达的通道桩（模拟 Stage 2 接入服务商之后的形态；测试内不产生任何外部副作用）。 */
    private static class DeliveringSender implements SmsSender {
        @Override
        public String providerName() {
            return "test-real";
        }

        @Override
        public boolean deliversRealSms() {
            return true;
        }

        @Override
        public void send(SmsMessage message) {
            // 测试桩：不做任何网络调用
        }
    }

    private static class StubStepUpMapper implements AdminStepUpMapper {
        @Override
        public int insert(AdminStepUpRow row) {
            return 1;
        }

        @Override
        public AdminStepUpRow selectValid(long userId, String jti) {
            return null;
        }

        @Override
        public int revokeByUserAndJti(long userId, String jti, String reason) {
            return 0;
        }

        @Override
        public int revokeAllByUser(long userId, String reason) {
            return 0;
        }
    }

    private static class StubAuditMapper implements AdminAuditMapper {
        @Override
        public int insert(AuditRow row) {
            return 1;
        }
    }

    private static class StubIdentity implements Identity {
        @Override
        public long id() {
            return USER_ID;
        }

        @Override
        public String userNo() {
            return "T100001";
        }

        @Override
        public List<String> roles() {
            return List.of("customer");
        }

        @Override
        public boolean hasRole(String role) {
            return "customer".equalsIgnoreCase(role);
        }

        @Override
        public String jti() {
            return "jti-test";
        }
    }

    /** 供未来用例复用的时间夹具（当前用例不依赖具体时间）。 */
    @SuppressWarnings("unused")
    private static LocalDateTime now() {
        return LocalDateTime.now();
    }
}
