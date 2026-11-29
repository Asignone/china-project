package com.zhichi.zhichibackend.config;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@link StartupGuard} 的 step-up 配置校验（T0-6）。
 *
 * <p>单一环境配置体系（W8）：不再有"生产禁止开发码/禁止关闭强制校验"这类环境专属规则，
 * 只保留与环境无关的配置正确性校验（SG-3：开发码不得与登录码相同、TTL 区间）。
 *
 * <p>不加载 Spring：直接 new 出配置对象，调用真实的 {@code validate()}，
 * 断言的是真实校验逻辑而不是复述的规则。
 */
class StartupGuardStepUpTest {

    @Test
    @DisplayName("SG-3：DEV_STEP_UP_CODE == DEV_LOGIN_CODE → 拒绝启动")
    void devCodeEqualsLoginCodeIsRejected() {
        AuthProperties auth = TestGuards.auth();
        auth.getDevLogin().setCode("123456");
        auth.getAdminStepUp().setDevCode("123456");

        IllegalStateException e = assertThrows(IllegalStateException.class,
                () -> TestGuards.guard(auth));

        assertTrue(e.getMessage().contains("SG-3"), "必须点名 SG-3：" + e.getMessage());
    }

    @Test
    @DisplayName("独立 dev 码 → 正常通过")
    void devWithIndependentCodeStarts() {
        AuthProperties auth = TestGuards.auth();
        auth.getDevLogin().setCode("123456");
        auth.getAdminStepUp().setDevCode("654321");

        assertDoesNotThrow(() -> TestGuards.guard(auth));
    }

    @Test
    @DisplayName("step-up TTL 越界（>8h）→ 拒绝启动")
    void stepUpTtlOutOfRangeIsRejected() {
        AuthProperties auth = TestGuards.auth();
        auth.getAdminStepUp().setTtl(java.time.Duration.ofHours(9));

        IllegalStateException e = assertThrows(IllegalStateException.class,
                () -> TestGuards.guard(auth));

        assertTrue(e.getMessage().contains("admin-step-up.ttl"), e.getMessage());
    }

    @Test
    @DisplayName("DEV_STEP_UP_CODE 非 6 位数字 → 拒绝启动")
    void stepUpCodeNotSixDigitsIsRejected() {
        AuthProperties auth = TestGuards.auth();
        auth.getAdminStepUp().setDevCode("abc");

        IllegalStateException e = assertThrows(IllegalStateException.class,
                () -> TestGuards.guard(auth));

        assertTrue(e.getMessage().contains("DEV_STEP_UP_CODE"), e.getMessage());
    }
}
