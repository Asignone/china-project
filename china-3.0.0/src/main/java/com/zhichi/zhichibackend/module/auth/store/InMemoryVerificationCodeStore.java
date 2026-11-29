package com.zhichi.zhichibackend.module.auth.store;

import com.zhichi.zhichibackend.common.exception.BizException;
import com.zhichi.zhichibackend.common.exception.ErrorCode;
import com.zhichi.zhichibackend.config.AuthProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 内存版验证码存储（技术方案 V2.1.1 §7.1 / §7.2）。
 *
 * <p>生命周期：TTL 300s 从<b>签发成功那一刻</b>起算；校验通过立即消费（同一码第二次必失败）；
 * 同号连错 5 次锁 15 分钟；申请侧按「同号间隔 / 同号小时配额 / 同 IP 小时配额」三重限流。
 *
 * <p>冷却期内重复申请<b>不重发</b>：直接 429/40006，已签发的码继续有效（避免"新码顶掉旧码"把用户锁死）。
 * 冷却过后的正常申请会覆盖旧 challenge，旧码立即失效。
 *
 * <p>已知限制（P1 接受）：进程重启后所有 challenge 与计数清零；多实例不共享。
 * 后续替换点即本接口的 Redis 实现，调用方不改。
 */
@Component
public class InMemoryVerificationCodeStore implements VerificationCodeStore {

    private static final Logger log = LoggerFactory.getLogger(InMemoryVerificationCodeStore.class);

    /** 验证码有效期（方案 §7.1 固定 300s） */
    private static final long TTL_MILLIS = 300_000L;
    /** 同号连错上限 */
    private static final int MAX_FAILS = 5;
    /** 锁定时长 */
    private static final long LOCK_MILLIS = 15 * 60_000L;
    /** 小时窗口 */
    private static final long HOUR_MILLIS = 3_600_000L;
    /** 清扫节流 */
    private static final long SWEEP_INTERVAL_MILLIS = 60_000L;
    /**
     * 过期记录保留期：验证码过期后仍保留 10 分钟再清扫。
     *
     * <p>否则清扫一过，{@code verify} 就分不清「从未申请」（40002）与「已过期」（40004），
     * 用户会看到误导性的"请先获取验证码"。超过保留期后统一回落为 40002，属可接受的降级。
     */
    private static final long EXPIRE_GRACE_MILLIS = 10 * 60_000L;

    private record Challenge(String codeHash, long issuedAtMillis, int failCount) {
    }

    /** 固定窗口计数：windowStartMillis 起，count 次 */
    private static final class Window {
        long windowStartMillis;
        long lastIssuedMillis;
        int count;
    }

    private final Map<String, Challenge> challenges = new ConcurrentHashMap<>();
    private final Map<String, Window> phoneWindows = new ConcurrentHashMap<>();
    private final Map<String, Window> ipWindows = new ConcurrentHashMap<>();
    private final Map<String, Long> locks = new ConcurrentHashMap<>();

    private final long intervalMillis;
    private final int hourlyLimit;
    private final int ipHourlyLimit;

    /**
     * 时间源。生产用 {@link System#currentTimeMillis()}；单测注入可控时钟，
     * 用来验证 300s 过期这类"等不起"的边界，而不必真的 sleep 5 分钟。
     */
    private final java.util.function.LongSupplier clock;

    private volatile long lastSweepMillis;

    /**
     * 生产构造器。显式 {@code @Autowired}：本类另有一个包级可见的"可注入时钟"构造器供单测使用，
     * 两个构造器并存时 Spring 必须靠注解选出生产入口（否则启动报 No default constructor）。
     */
    @org.springframework.beans.factory.annotation.Autowired
    public InMemoryVerificationCodeStore(AuthProperties authProperties) {
        this(authProperties, System::currentTimeMillis);
    }

    /** 包级可见：仅供同包单测注入时钟。 */
    InMemoryVerificationCodeStore(AuthProperties authProperties,
                                  java.util.function.LongSupplier clock) {
        this.intervalMillis = authProperties.getSms().getInterval().toMillis();
        this.hourlyLimit = authProperties.getSms().getHourlyLimit();
        this.ipHourlyLimit = authProperties.getSms().getIpHourlyLimit();
        this.clock = clock;
    }

    @Override
    public void issue(String scene, String phoneHash, String clientIp, String plainCode) {
        long now = clock.getAsLong();
        sweepIfDue(now);

        // T0-6：key 加场景前缀，使 admin_step_up 与 login 的验证码/限流互相隔离
        String key = sceneKey(scene, phoneHash);
        requireNotLocked(key, now);

        Window phoneWindow = phoneWindows.computeIfAbsent(key, k -> new Window());
        synchronized (phoneWindow) {
            // 同号冷却：不重发，旧码继续有效
            if (intervalMillis > 0 && phoneWindow.lastIssuedMillis > 0
                    && now - phoneWindow.lastIssuedMillis < intervalMillis) {
                long retryAfter = secondsUntil(phoneWindow.lastIssuedMillis + intervalMillis, now);
                throw BizException.withData(ErrorCode.CODE_TOO_FREQUENT,
                        "验证码发送过于频繁，请 " + retryAfter + " 秒后再试", Map.of("retryAfter", retryAfter));
            }
            if (now - phoneWindow.windowStartMillis >= HOUR_MILLIS) {
                phoneWindow.windowStartMillis = now;
                phoneWindow.count = 0;
            }
            if (phoneWindow.count >= hourlyLimit) {
                long retryAfter = secondsUntil(phoneWindow.windowStartMillis + HOUR_MILLIS, now);
                throw BizException.withData(ErrorCode.CODE_TOO_FREQUENT,
                        "该号码获取验证码次数过多，请 " + retryAfter + " 秒后再试", Map.of("retryAfter", retryAfter));
            }
            phoneWindow.count++;
            phoneWindow.lastIssuedMillis = now;
        }

        if (clientIp != null && !clientIp.isBlank()) {
            Window ipWindow = ipWindows.computeIfAbsent(clientIp, k -> new Window());
            synchronized (ipWindow) {
                if (now - ipWindow.windowStartMillis >= HOUR_MILLIS) {
                    ipWindow.windowStartMillis = now;
                    ipWindow.count = 0;
                }
                if (ipWindow.count >= ipHourlyLimit) {
                    long retryAfter = secondsUntil(ipWindow.windowStartMillis + HOUR_MILLIS, now);
                    throw BizException.withData(ErrorCode.CODE_TOO_FREQUENT,
                            "当前网络获取验证码次数过多，请 " + retryAfter + " 秒后再试", Map.of("retryAfter", retryAfter));
                }
                ipWindow.count++;
            }
        }

        // 覆盖旧 challenge：冷却过后的新码生效，旧码立即失效
        challenges.put(key, new Challenge(sha256(plainCode), now, 0));
    }

    @Override
    public void verify(String scene, String phoneHash, String plainCode) {
        long now = clock.getAsLong();
        sweepIfDue(now);

        String key = sceneKey(scene, phoneHash);
        requireNotLocked(key, now);

        Challenge challenge = challenges.get(key);
        if (challenge == null) {
            throw new BizException(ErrorCode.CODE_WRONG, "请先获取验证码");
        }
        if (now - challenge.issuedAtMillis() > TTL_MILLIS) {
            challenges.remove(key);
            throw new BizException(ErrorCode.CODE_EXPIRED);
        }

        boolean matched = MessageDigest.isEqual(
                challenge.codeHash().getBytes(StandardCharsets.UTF_8),
                sha256(plainCode).getBytes(StandardCharsets.UTF_8));
        if (!matched) {
            int fails = challenge.failCount() + 1;
            if (fails >= MAX_FAILS) {
                challenges.remove(key);
                locks.put(key, now + LOCK_MILLIS);
                log.info("验证码错误次数达到上限，锁定 {} 分钟", LOCK_MILLIS / 60_000);
                throw BizException.withData(ErrorCode.CODE_LOCKED,
                        "验证码错误次数过多，请 " + (LOCK_MILLIS / 1000) + " 秒后再试",
                        Map.of("retryAfter", LOCK_MILLIS / 1000));
            }
            challenges.put(key, new Challenge(challenge.codeHash(), challenge.issuedAtMillis(), fails));
            throw new BizException(ErrorCode.CODE_WRONG);
        }

        // 一次性：无论后续建号是否成功，都不允许重复使用同一码
        challenges.remove(key);
    }

    /** 场景 key：{@code scene + ':' + phoneHash}，保证不同场景互不干扰。 */
    private static String sceneKey(String scene, String phoneHash) {
        return (scene == null || scene.isBlank() ? SCENE_LOGIN : scene) + ':' + phoneHash;
    }

    @Override
    public void discard(String scene, String phoneHash) {
        // 只删 challenge：频控窗口（phoneWindows / ipWindows）保留，失败尝试仍计入配额
        challenges.remove(sceneKey(scene, phoneHash));
    }

    private void requireNotLocked(String key, long now) {
        Long lockUntil = locks.get(key);
        if (lockUntil == null) {
            return;
        }
        if (lockUntil <= now) {
            locks.remove(key);
            return;
        }
        long retryAfter = secondsUntil(lockUntil, now);
        throw BizException.withData(ErrorCode.CODE_LOCKED,
                "验证码错误次数过多，请 " + retryAfter + " 秒后再试", Map.of("retryAfter", retryAfter));
    }

    /** 懒过期 + 节流清扫，避免不活跃号码长期占内存 */
    private void sweepIfDue(long now) {
        if (now - lastSweepMillis < SWEEP_INTERVAL_MILLIS) {
            return;
        }
        lastSweepMillis = now;
        challenges.entrySet().removeIf(
                e -> now - e.getValue().issuedAtMillis() > TTL_MILLIS + EXPIRE_GRACE_MILLIS);
        phoneWindows.entrySet().removeIf(e -> now - e.getValue().lastIssuedMillis > HOUR_MILLIS);
        ipWindows.entrySet().removeIf(e -> now - e.getValue().windowStartMillis > HOUR_MILLIS);
        locks.entrySet().removeIf(e -> e.getValue() <= now);
    }

    private static long secondsUntil(long deadlineMillis, long now) {
        return Math.max(1L, (deadlineMillis - now + 999) / 1000);
    }

    private static String sha256(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 不可用", e);
        }
    }
}
