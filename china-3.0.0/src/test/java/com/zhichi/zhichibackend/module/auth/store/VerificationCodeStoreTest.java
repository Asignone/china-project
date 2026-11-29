package com.zhichi.zhichibackend.module.auth.store;

import com.zhichi.zhichibackend.common.exception.BizException;
import com.zhichi.zhichibackend.common.exception.ErrorCode;
import com.zhichi.zhichibackend.config.AuthProperties;
import com.zhichi.zhichibackend.config.TestGuards;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * {@link InMemoryVerificationCodeStore} 的场景化改造单测（T0-6）。
 *
 * <p>改造点：存储 key 从 {@code phoneHash} 变为 {@code scene + ':' + phoneHash}。
 * 这里要证明两件事：
 * <ol>
 *   <li><b>场景互不干扰</b>：登录码不能用于 step-up，step-up 码也不能用于登录（否则一次登录码即可提权）；</li>
 *   <li><b>登录链路行为不变</b>：不带 scene 的旧方法仍按 {@code login} 语义工作（T08 的 62 条冒烟不能被改写）。</li>
 * </ol>
 *
 * <p>过期/锁定这类边界用注入时钟推进，不 sleep。
 */
class VerificationCodeStoreTest {

    private static final String HASH = "a".repeat(64);
    private static final String IP = "127.0.0.1";
    private static final String CODE = "654321";

    private final AtomicLong now = new AtomicLong(1_700_000_000_000L);
    private InMemoryVerificationCodeStore store;

    @BeforeEach
    void setUp() {
        AuthProperties props = TestGuards.auth();
        // 单测里不测限流冷却，置 0 让每次 issue 都生效
        props.getSms().setInterval(Duration.ZERO);
        props.getSms().setHourlyLimit(20);
        props.getSms().setIpHourlyLimit(200);
        store = new InMemoryVerificationCodeStore(props, now::get);
    }

    @Test
    @DisplayName("① 场景隔离：登录码不能用于 step-up，step-up 码不能用于登录")
    void scenesAreIsolated() {
        store.issue(VerificationCodeStore.SCENE_LOGIN, HASH, IP, CODE);

        BizException wrongScene = assertThrows(BizException.class,
                () -> store.verify(VerificationCodeStore.SCENE_ADMIN_STEP_UP, HASH, CODE));
        assertEquals(ErrorCode.CODE_WRONG, wrongScene.getErrorCode(), "step-up 不应看到登录场景的码");

        // 反向：step-up 发码后，登录场景也取不到
        store.issue(VerificationCodeStore.SCENE_ADMIN_STEP_UP, HASH, IP, "111111");
        BizException reverse = assertThrows(BizException.class,
                () -> store.verify(VerificationCodeStore.SCENE_LOGIN, HASH, "111111"));
        assertEquals(ErrorCode.CODE_WRONG, reverse.getErrorCode());

        // 各自场景内的码仍然有效（隔离不是靠"清空"实现的）
        assertDoesNotThrow(() -> store.verify(VerificationCodeStore.SCENE_LOGIN, HASH, CODE));
        assertDoesNotThrow(() -> store.verify(VerificationCodeStore.SCENE_ADMIN_STEP_UP, HASH, "111111"));
    }

    @Test
    @DisplayName("② 一次性：同一码第二次校验失败（40002）")
    void codeIsSingleUse() {
        store.issue(VerificationCodeStore.SCENE_ADMIN_STEP_UP, HASH, IP, CODE);
        store.verify(VerificationCodeStore.SCENE_ADMIN_STEP_UP, HASH, CODE);

        BizException e = assertThrows(BizException.class,
                () -> store.verify(VerificationCodeStore.SCENE_ADMIN_STEP_UP, HASH, CODE));
        assertEquals(ErrorCode.CODE_WRONG, e.getErrorCode());
    }

    @Test
    @DisplayName("③ 连错 5 次 → 锁定 15 分钟，锁定期内正确码也拒绝（40005）")
    void fiveWrongAttemptsLockTheScene() {
        store.issue(VerificationCodeStore.SCENE_ADMIN_STEP_UP, HASH, IP, CODE);
        for (int i = 1; i <= 4; i++) {
            BizException e = assertThrows(BizException.class,
                    () -> store.verify(VerificationCodeStore.SCENE_ADMIN_STEP_UP, HASH, "000000"));
            assertEquals(ErrorCode.CODE_WRONG, e.getErrorCode(), "第 " + i + " 次错误应是 40002");
        }

        BizException fifth = assertThrows(BizException.class,
                () -> store.verify(VerificationCodeStore.SCENE_ADMIN_STEP_UP, HASH, "000000"));
        assertEquals(ErrorCode.CODE_LOCKED, fifth.getErrorCode());

        BizException correctButLocked = assertThrows(BizException.class,
                () -> store.verify(VerificationCodeStore.SCENE_ADMIN_STEP_UP, HASH, CODE));
        assertEquals(ErrorCode.CODE_LOCKED, correctButLocked.getErrorCode(), "锁定优先于正确码");
    }

    @Test
    @DisplayName("④ 超过 300s → 40004（用可控时钟推进，不 sleep）")
    void codeExpiresAfterTtl() {
        store.issue(VerificationCodeStore.SCENE_ADMIN_STEP_UP, HASH, IP, CODE);

        now.addAndGet(301_000L);

        BizException e = assertThrows(BizException.class,
                () -> store.verify(VerificationCodeStore.SCENE_ADMIN_STEP_UP, HASH, CODE));
        assertEquals(ErrorCode.CODE_EXPIRED, e.getErrorCode());
    }

    @Test
    @DisplayName("⑤ 登录链路兼容：不带 scene 的旧方法仍等价于 login 场景")
    void legacyMethodsStillBehaveAsLogin() {
        store.issue(HASH, IP, CODE);

        assertDoesNotThrow(() -> store.verify(HASH, CODE));
        // 旧方法写入的码同时存在于 login 场景，step-up 场景读不到
        store.issue(HASH, IP, "222222");
        assertEquals(ErrorCode.CODE_WRONG, assertThrows(BizException.class,
                () -> store.verify(VerificationCodeStore.SCENE_ADMIN_STEP_UP, HASH, "222222")).getErrorCode());
    }
}
