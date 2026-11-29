package com.zhichi.zhichibackend.config;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 启动配置校验（单一环境配置体系 W8）。
 *
 * <p>单一环境下 {@code StartupGuard} 不再做 dev/test/prod 环境判定，只保留
 * "与运行环境无关"的配置正确性校验。这组用例把真实事故钉死在测试里：
 * <ol>
 *   <li><b>密钥缺失/非法</b>：JWT / PII / 手机号密钥缺失或格式错误 → 拒绝启动；</li>
 *   <li><b>开发登录启用但配置残缺</b>：验证码非 6 位 / 白名单为空或非法 → 拒绝启动；</li>
 *   <li><b>step-up 参数冲突</b>：开发码与登录码相同 → 拒绝启动（SG-3）；</li>
 *   <li><b>短信通道未实现</b>：填了不支持的服务商 → 拒绝启动，不假装已接入。</li>
 * </ol>
 *
 * <p>全部直接调用真实的 {@code validate()}（不加载 Spring），断言真实的拒绝行为。
 */
class StartupGuardConfigTest {

    @Test
    @DisplayName("合法配置（密钥齐全 + mock 短信）→ 允许启动")
    void validConfigStarts() {
        assertDoesNotThrow(() -> TestGuards.guard(TestGuards.auth()));
    }

    @Test
    @DisplayName("JWT_SECRET 缺失 → 拒绝启动")
    void missingJwtSecretIsRejected() {
        AuthProperties auth = new AuthProperties();
        auth.getJwt().setSecret("");

        IllegalStateException e = assertThrows(IllegalStateException.class,
                () -> TestGuards.guard(auth));
        assertTrue(e.getMessage().contains("JWT_SECRET"), e.getMessage());
    }

    @Test
    @DisplayName("JWT_SECRET 不是合法 Base64 → 拒绝启动")
    void invalidBase64JwtSecretIsRejected() {
        AuthProperties auth = TestGuards.auth();
        auth.getJwt().setSecret("!!!not-base64!!!");

        IllegalStateException e = assertThrows(IllegalStateException.class,
                () -> TestGuards.guard(auth));
        assertTrue(e.getMessage().contains("Base64"), e.getMessage());
    }

    @Test
    @DisplayName("开发登录启用但 DEV_LOGIN_CODE 非 6 位 → 拒绝启动")
    void devLoginEnabledWithBadCodeIsRejected() {
        AuthProperties auth = TestGuards.auth();
        auth.getDevLogin().setEnabled(true);
        auth.getDevLogin().setCode("123");

        IllegalStateException e = assertThrows(IllegalStateException.class,
                () -> TestGuards.guard(auth));
        assertTrue(e.getMessage().contains("DEV_LOGIN_CODE"), e.getMessage());
    }

    @Test
    @DisplayName("开发登录启用但白名单为空 → 拒绝启动")
    void devLoginEnabledWithEmptyWhitelistIsRejected() {
        AuthProperties auth = TestGuards.auth();
        auth.getDevLogin().setEnabled(true);
        auth.getDevLogin().setCode("123456");
        auth.getDevLogin().setWhitelist("");

        IllegalStateException e = assertThrows(IllegalStateException.class,
                () -> TestGuards.guard(auth));
        assertTrue(e.getMessage().contains("DEV_LOGIN_WHITELIST"), e.getMessage());
    }

    @Test
    @DisplayName("SG-3：DEV_STEP_UP_CODE 与 DEV_LOGIN_CODE 相同 → 拒绝启动")
    void stepUpCodeEqualToLoginCodeIsRejected() {
        AuthProperties auth = TestGuards.auth();
        auth.getDevLogin().setCode("123456");
        auth.getAdminStepUp().setDevCode("123456");

        IllegalStateException e = assertThrows(IllegalStateException.class,
                () -> TestGuards.guard(auth));
        assertTrue(e.getMessage().contains("SG-3"), e.getMessage());
    }

    @Test
    @DisplayName("未实现的服务商（aliyun）→ 拒绝启动，不假装已接入")
    void unimplementedProviderIsRejected() {
        SmsProperties sms = new SmsProperties();
        sms.setProvider("aliyun");

        IllegalStateException e = assertThrows(IllegalStateException.class,
                () -> TestGuards.guard(TestGuards.auth(), TestGuards.pii(), new ContentProperties(),
                        new CorsProperties(), sms));
        assertTrue(e.getMessage().contains("尚未实现"), e.getMessage());
    }
}
