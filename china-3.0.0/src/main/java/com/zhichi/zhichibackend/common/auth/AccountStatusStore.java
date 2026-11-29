package com.zhichi.zhichibackend.common.auth;

import com.zhichi.zhichibackend.config.AuthProperties;
import com.zhichi.zhichibackend.module.auth.mapper.UserAccountStatusMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.concurrent.ConcurrentHashMap;

/**
 * 账号状态本地缓存（技术方案 V2.1.1 §9.5 / R6）。
 *
 * <p>每个受保护请求都要判断账号是否仍可用，直查库会把鉴权路径变成 DB 瓶颈，
 * 因此在进程内缓存 {@code status + deleted_at}，TTL 取 {@code zhichi.auth.account-cache.ttl}（默认 5m）。
 *
 * <p><b>最大状态延迟 = TTL（300s）</b>：从"该账号状态被读入缓存"起算，
 * 管理员把账号置为 disabled 后，最迟 5 分钟内在本实例生效；缓存未命中时下一次请求即生效。
 * 这是 P1 明确接受的限制（单机部署、无支付链路），多实例前必须换共享缓存。
 *
 * <p>四条实现约束：
 * <ol>
 *   <li>懒过期：读取时 {@code now - loadedAt >= ttl} 视为未命中并重载；</li>
 *   <li>节流清扫：距上次清扫超过 60s 时清掉过期条目，防止不活跃账号长期占内存；</li>
 *   <li>容量兜底：条目数达上限后停止写入（退化为每请求直查库），只告警一次；</li>
 *   <li>失败即拒绝：DB 异常或查不到记录都返回不可用，<b>不放行</b>（fail-closed）。</li>
 * </ol>
 */
@Component
public class AccountStatusStore {

    private static final Logger log = LoggerFactory.getLogger(AccountStatusStore.class);

    /** 条目上限：P1 只有 19 个账号，纯属防御性兜底。 */
    private static final int MAX_ENTRIES = 50_000;

    /** 清扫间隔。 */
    private static final long SWEEP_INTERVAL_MILLIS = 60_000L;

    private record Entry(boolean active, long loadedAtMillis) {
    }

    private final ConcurrentHashMap<Long, Entry> cache = new ConcurrentHashMap<>();
    private final UserAccountStatusMapper mapper;
    private final long ttlMillis;

    private volatile long lastSweepAt;
    private volatile boolean capacityWarned;

    public AccountStatusStore(UserAccountStatusMapper mapper, AuthProperties authProperties) {
        this.mapper = mapper;
        this.ttlMillis = authProperties.getAccountCache().getTtl().toMillis();
    }

    /**
     * 主动失效（C14 / T0-5）：角色或状态变更后立即生效，把延迟从 TTL(5m) 降到 0。
     *
     * <p>调用点：审批通过授予 artisan、撤销 artisan、账号禁用（P3）。只清缓存，不改 TTL。
     */
    public void evict(long userId) {
        cache.remove(userId);
    }

    /**
     * 账号是否可用（存在 + 未软删 + status=active）。 */
    public boolean isActive(long userId) {
        long now = System.currentTimeMillis();
        sweepIfDue(now);

        Entry cached = cache.get(userId);
        if (cached != null && now - cached.loadedAtMillis() < ttlMillis) {
            return cached.active();
        }

        boolean active = load(userId);
        if (cache.size() >= MAX_ENTRIES) {
            if (!capacityWarned) {
                capacityWarned = true;
                log.warn("账号状态缓存已达 {} 条上限，停止写入并退化为直查库", MAX_ENTRIES);
            }
            return active;
        }
        cache.put(userId, new Entry(active, now));
        return active;
    }

    /**
     * 只读一次库；异常与"查不到"都按不可用处理。
     *
     * <p>查不到按不可用（40105）而不是 40101：token 本身是合法的，
     * 只是账号已不存在，语义上属于"账号不可用"，与"未认证"区分开更利于排查。
     */
    private boolean load(long userId) {
        try {
            UserAccountStatusMapper.AccountStatusRow row = mapper.selectStatus(userId);
            if (row == null) {
                return false;
            }
            if (row.getDeletedAt() != null) {
                return false;
            }
            return "active".equalsIgnoreCase(row.getStatus());
        } catch (RuntimeException e) {
            log.warn("账号状态查询失败 userId={} reason={}，本次按不可用处理", userId, e.getClass().getSimpleName());
            return false;
        }
    }

    private void sweepIfDue(long now) {
        if (now - lastSweepAt < SWEEP_INTERVAL_MILLIS || cache.isEmpty()) {
            return;
        }
        lastSweepAt = now;
        int before = cache.size();
        cache.entrySet().removeIf(e -> now - e.getValue().loadedAtMillis() >= ttlMillis);
        int removed = before - cache.size();
        if (removed > 0) {
            log.debug("账号状态缓存清扫：移除 {} 条，剩余 {} 条", removed, cache.size());
        }
    }
}
