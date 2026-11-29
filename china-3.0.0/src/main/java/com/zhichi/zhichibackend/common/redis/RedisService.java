package com.zhichi.zhichibackend.common.redis;

import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.concurrent.TimeUnit;

/**
 * 通用 Redis 读写封装（基础设施，不含任何业务语义）。
 *
 * <h2>边界</h2>
 * 这里只做"键值怎么存、怎么取、怎么过期"，<b>不放业务规则</b>：没有"商品缓存 5 分钟"、
 * 没有缓存穿透/击穿的策略、没有分布式锁。业务侧要缓存时自己组合这些原子操作，
 * 需要业务 TTL 就在这里传 {@link Duration}。
 *
 * <h2>值的序列化</h2>
 * 走 {@code RedisTemplate<String, Object>}，值是一段 JSON，Redis 里肉眼可读、redis-cli 可直接看。
 * 键与 Hash 键都是纯字符串。
 *
 * <h2>异常</h2>
 * <b>不吞异常</b>：连接失败、超时、序列化失败都以 Spring 的 {@code DataAccessException}
 * （如 {@code RedisConnectionFailureException}）向上抛。理由是这个类没有能力判断
 * "降级返回 null 是否安全"——那要业务决定。若某条业务希望 Redis 故障不影响主流程，
 * 应在调用处 try/catch 并显式记录，而不是在这里统一吞掉、让故障隐形。
 *
 * <h2>计数器</h2>
 * {@link #increment(String)} 用 {@code StringRedisTemplate} 发 {@code INCR}，
 * 只对"纯数字字面量"的键成立。用 {@link #set(String, Object)} 存的数字（{@code Long}/{@code Integer}）
 * 序列化后与裸数字同形（{@code 42}），可以混用；但用 {@code set} 存的<b>字符串</b>是带引号的
 * JSON 字符串（{@code "42"}），对它的键做 {@code INCR} 会失败。计数器请只用 {@code increment}。
 */
@Service
public class RedisService {

    private final StringRedisTemplate stringRedisTemplate;

    private final RedisTemplate<String, Object> redisTemplate;

    public RedisService(StringRedisTemplate stringRedisTemplate,
                        RedisTemplate<String, Object> redisTemplate) {
        this.stringRedisTemplate = stringRedisTemplate;
        this.redisTemplate = redisTemplate;
    }

    /**
     * 写入值，不设过期时间（永不过期）。
     *
     * <p>不设过期的键必须由业务保证会被删除或覆盖，否则就是内存泄漏。
     */
    public void set(String key, Object value) {
        redisTemplate.opsForValue().set(requireKey(key), requireValue(value));
    }

    /**
     * 写入值并设过期时间。
     *
     * @param ttl 必须为正；{@code null}/{@code 0}/负数一律拒绝——"传 0 等于不过期"这种歧义
     *            在线上会表现为"缓存永不失效"，宁可在这里抛错
     */
    public void set(String key, Object value, Duration ttl) {
        redisTemplate.opsForValue().set(requireKey(key), requireValue(value), requireTtl(ttl));
    }

    /**
     * 读取值；键不存在返回 {@code null}。
     *
     * <p>返回的是反序列化后的对象，类型由写入时的 {@code @class} 决定，调用方按已知类型强转
     * （白名单见 {@code RedisConfig#typeValidator()}）。
     */
    public Object get(String key) {
        return redisTemplate.opsForValue().get(requireKey(key));
    }

    /**
     * 删除键。
     *
     * @return 是否真的删掉了（键本来就不存在时为 {@code false}）
     */
    public boolean delete(String key) {
        return Boolean.TRUE.equals(redisTemplate.delete(requireKey(key)));
    }

    /**
     * 键是否存在。
     */
    public boolean exists(String key) {
        return Boolean.TRUE.equals(redisTemplate.hasKey(requireKey(key)));
    }

    /**
     * 给已存在的键设过期时间。
     *
     * @return 是否设置成功；键不存在时为 {@code false}
     */
    public boolean expire(String key, Duration ttl) {
        return Boolean.TRUE.equals(redisTemplate.expire(requireKey(key), requireTtl(ttl)));
    }

    /**
     * 查询剩余存活时间。
     *
     * @return 剩余 TTL；<b>键不存在或键未设过期时间都返回 {@code null}</b>。
     *         两者语义不同，需要区分时先用 {@link #exists(String)} 判断
     */
    public Duration getExpire(String key) {
        Long seconds = redisTemplate.getExpire(requireKey(key), TimeUnit.SECONDS);
        // -1 = 有键无 TTL（永不过期）；-2 = 键不存在；null = pipeline/事务模式下无返回值
        if (seconds == null || seconds < 0) {
            return null;
        }
        return Duration.ofSeconds(seconds);
    }

    /**
     * 原子自增 1，返回自增后的值；键不存在时按 0 起算（Redis {@code INCR} 语义）。
     *
     * <p>只用 {@code StringRedisTemplate}：{@code INCR} 是字符串命令，与 JSON 序列化器无关。
     *
     * @throws IllegalStateException 在 pipeline/事务上下文里拿不到返回值时
     */
    public long increment(String key) {
        Long value = stringRedisTemplate.opsForValue().increment(requireKey(key));
        if (value == null) {
            throw new IllegalStateException("INCR 未返回结果（pipeline/事务上下文不支持直接取值）：" + key);
        }
        return value;
    }

    /**
     * 键不存在时才写入，并设过期时间（Redis {@code SET NX PX} 语义，单命令原子）。
     *
     * <p>用途是"占位"类场景（如幂等标记、简单的首次访问判定），<b>不是分布式锁</b>：
     * 它没有持有者标识、没有续期、没有安全释放，做锁请另建方案。
     *
     * @return {@code true} 表示本次写入成功（首次）；{@code false} 表示键已存在（重复）
     */
    public boolean setIfAbsent(String key, Object value, Duration ttl) {
        return Boolean.TRUE.equals(redisTemplate.opsForValue()
                .setIfAbsent(requireKey(key), requireValue(value), requireTtl(ttl)));
    }

    private static String requireKey(String key) {
        if (key == null || key.isBlank()) {
            throw new IllegalArgumentException("Redis key 不能为空");
        }
        return key;
    }

    private static Object requireValue(Object value) {
        if (value == null) {
            throw new IllegalArgumentException("Redis value 不能为 null（要表达\"缺失\"请删除键）");
        }
        return value;
    }

    private static Duration requireTtl(Duration ttl) {
        if (ttl == null) {
            throw new IllegalArgumentException("Redis TTL 不能为 null（要永久请用不传 TTL 的重载）");
        }
        if (ttl.isZero() || ttl.isNegative()) {
            throw new IllegalArgumentException("Redis TTL 必须为正数，实际为 " + ttl);
        }
        return ttl;
    }
}
