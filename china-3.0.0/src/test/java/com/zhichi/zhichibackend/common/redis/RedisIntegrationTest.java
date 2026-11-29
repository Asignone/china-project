package com.zhichi.zhichibackend.common.redis;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.health.actuate.endpoint.HealthDescriptor;
import org.springframework.boot.health.actuate.endpoint.HealthEndpoint;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.serializer.JdkSerializationRedisSerializer;
import org.springframework.data.redis.serializer.SerializationException;
import org.springframework.data.redis.serializer.StringRedisSerializer;

import java.time.Duration;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Redis 基础设施的真实连接集成测试。
 *
 * <p><b>这不是 mock 测试</b>：连接的是 {@code spring.data.redis.*} 指向的真实 Redis
 * （地址由本机 {@code .env} 的 {@code REDIS_HOST} / {@code REDIS_PORT} 提供，源码里不写死）。
 * Redis 不可达时本类会直接失败，不会跳过、也不会伪造通过——这正是不用 {@code @MockBean} /
 * 不写内存桩的原因。
 *
 * <h2>为什么不会污染开发库</h2>
 * <ul>
 *   <li>所有键都以 {@value #KEY_PREFIX} 开头，每个用例在 {@code finally} 里删自己写的键；</li>
 *   <li>不使用 {@code FLUSHDB} / {@code FLUSHALL}，也不假设库里没有别人的数据；</li>
 *   <li>计数器同理：{@code increment} 用的是带前缀的独立键，不碰业务键。</li>
 * </ul>
 */
@SpringBootTest
@DisplayName("Redis 基础设施（真实连接）")
class RedisIntegrationTest {

    /** 测试键统一前缀；清理时据此定位，绝不整库清空。 */
    private static final String KEY_PREFIX = "zhichi:test:redis:";

    @Autowired
    private StringRedisTemplate stringRedisTemplate;

    @Autowired
    private RedisTemplate<String, Object> redisTemplate;

    @Autowired
    private RedisConnectionFactory connectionFactory;

    @Autowired
    private RedisService redisService;

    @Autowired
    private HealthEndpoint healthEndpoint;

    @Test
    @DisplayName("Spring 上下文能创建 Redis 相关 Bean，客户端为 Lettuce")
    void contextCreatesRedisBeans() {
        assertNotNull(stringRedisTemplate, "StringRedisTemplate 未装配");
        assertNotNull(redisTemplate, "RedisTemplate<String, Object> 未装配");
        assertInstanceOf(LettuceConnectionFactory.class, connectionFactory,
                "连接工厂应为 Lettuce（本项目未引入 Jedis），实际 " + connectionFactory.getClass().getName());

        assertInstanceOf(StringRedisSerializer.class, redisTemplate.getKeySerializer(), "Key 应使用 String 序列化");
        assertInstanceOf(StringRedisSerializer.class, redisTemplate.getHashKeySerializer(), "HashKey 应使用 String 序列化");
        assertFalse(redisTemplate.getValueSerializer() instanceof JdkSerializationRedisSerializer,
                "Value 不应使用 JDK 序列化，实际 " + redisTemplate.getValueSerializer().getClass().getName());
        assertFalse(redisTemplate.getHashValueSerializer() instanceof JdkSerializationRedisSerializer,
                "HashValue 不应使用 JDK 序列化，实际 " + redisTemplate.getHashValueSerializer().getClass().getName());
    }

    @Test
    @DisplayName("StringRedisTemplate 能写入并读回字符串")
    void stringRedisTemplateRoundTrip() {
        String key = KEY_PREFIX + "string";
        try {
            stringRedisTemplate.opsForValue().set(key, "执瓷-hello-中文");
            assertEquals("执瓷-hello-中文", stringRedisTemplate.opsForValue().get(key));
        } finally {
            stringRedisTemplate.delete(key);
        }
    }

    @Test
    @DisplayName("RedisTemplate 以 JSON 存取对象（不是 JDK 序列化）")
    void redisTemplateStoresObjectAsJson() {
        String key = KEY_PREFIX + "json-object";
        CachedPayload payload = new CachedPayload("商品 A", 7, List.of("tag-1", "tag-2"));
        try {
            redisTemplate.opsForValue().set(key, payload);

            Object read = redisTemplate.opsForValue().get(key);
            CachedPayload back = assertInstanceOf(CachedPayload.class, read,
                    "读回的对象应还原为原类型，实际 " + (read == null ? "null" : read.getClass().getName()));
            assertEquals(payload.name, back.name);
            assertEquals(payload.count, back.count);
            assertEquals(payload.tags, back.tags);

            // 落盘形态：必须是 JSON，且带 @class 类型提示；不能是 JDK 序列化的二进制
            String raw = stringRedisTemplate.opsForValue().get(key);
            assertNotNull(raw, "应能用字符串模板读到同一个键，说明值是可读文本");
            assertTrue(raw.startsWith("{"), "值应为 JSON 对象，实际：" + raw);
            assertTrue(raw.contains("\"@class\""), "应写入类型提示 @class，实际：" + raw);
            assertTrue(raw.contains("CachedPayload"), "类型提示应指向真实类型，实际：" + raw);
        } finally {
            redisTemplate.delete(key);
        }
    }

    @Test
    @DisplayName("TTL 生效：能读到剩余时间，且到期后键消失")
    void ttlTakesEffect() throws InterruptedException {
        String key = KEY_PREFIX + "ttl";
        String noTtlKey = KEY_PREFIX + "ttl-none";
        try {
            redisService.set(key, "v", Duration.ofSeconds(60));
            Duration remaining = redisService.getExpire(key);
            assertNotNull(remaining, "写入时给了 TTL，getExpire 不应为 null");
            assertTrue(remaining.getSeconds() > 0 && remaining.getSeconds() <= 60,
                    "剩余 TTL 应落在 (0, 60]，实际 " + remaining);

            // 真正等到过期：1s TTL，最多等 5s，键必须消失（证明 TTL 是 Redis 侧生效，不是只存了个数字）
            redisService.set(noTtlKey + ":short", "v", Duration.ofSeconds(1));
            long deadline = System.currentTimeMillis() + 5_000;
            while (redisService.exists(noTtlKey + ":short") && System.currentTimeMillis() < deadline) {
                Thread.sleep(200);
            }
            assertFalse(redisService.exists(noTtlKey + ":short"), "1s TTL 的键应在 5s 内过期消失");

            // 未设过期的键：getExpire 返回 null（有键但无 TTL），expire() 之后才有值
            redisService.set(noTtlKey, "v");
            assertNull(redisService.getExpire(noTtlKey), "未设过期的键 getExpire 应返回 null");
            assertTrue(redisService.expire(noTtlKey, Duration.ofSeconds(30)), "对已存在的键设过期应成功");
            assertNotNull(redisService.getExpire(noTtlKey), "设过期后应能读到 TTL");
        } finally {
            redisService.delete(key);
            redisService.delete(noTtlKey);
            redisService.delete(noTtlKey + ":short");
        }
    }

    @Test
    @DisplayName("increment 正常自增")
    void incrementWorks() {
        String key = KEY_PREFIX + "counter";
        try {
            assertEquals(1L, redisService.increment(key));
            assertEquals(2L, redisService.increment(key));
            assertEquals(3L, redisService.increment(key));
        } finally {
            redisService.delete(key);
        }
    }

    @Test
    @DisplayName("setIfAbsent：首次成功，重复失败")
    void setIfAbsentWinsOnlyOnce() {
        String key = KEY_PREFIX + "nx";
        try {
            assertTrue(redisService.setIfAbsent(key, "first", Duration.ofSeconds(30)), "首次写入应成功");
            assertFalse(redisService.setIfAbsent(key, "second", Duration.ofSeconds(30)), "键已存在，重复写入应失败");
            assertEquals("first", redisService.get(key), "值不应被第二次写入覆盖");
        } finally {
            redisService.delete(key);
        }
    }

    @Test
    @DisplayName("删除操作正常")
    void deleteRemovesKey() {
        String key = KEY_PREFIX + "delete";
        try {
            redisService.set(key, "v");
            assertTrue(redisService.exists(key), "刚写入的键应存在");
            assertTrue(redisService.delete(key), "首次删除应成功");
            assertFalse(redisService.exists(key), "删除后键应不存在");
            assertFalse(redisService.delete(key), "重复删除应返回 false");
        } finally {
            redisService.delete(key);
        }
    }

    @Test
    @DisplayName("非白名单类型被拒绝，不会无约束反序列化")
    void rejectsNonWhitelistedPolymorphicType() {
        String key = KEY_PREFIX + "evil-type";
        try {
            // 模拟"有人往 Redis 里塞了一条指向危险类的 JSON"——读的时候必须拒绝
            stringRedisTemplate.opsForValue().set(key,
                    "{\"@class\":\"java.lang.ProcessBuilder\",\"command\":[\"calc\"]}");
            assertThrows(SerializationException.class, () -> redisTemplate.opsForValue().get(key),
                    "白名单之外的类型必须反序列化失败，而不是实例化出来");
        } finally {
            stringRedisTemplate.delete(key);
        }
    }

    @Test
    @DisplayName("Actuator 健康检查里 Redis 组件的状态为 UP")
    void actuatorReportsRedisUp() {
        HealthDescriptor redis = healthEndpoint.healthForPath("redis");
        assertEquals("UP", redis.getStatus().getCode(), "actuator 的 redis 组件状态应为 UP");
    }

    /**
     * 缓存载荷样例：刻意写成<b>非 final</b> 的普通类。
     *
     * <p>放在 {@code com.zhichi.zhichibackend} 包下，才能命中
     * {@code RedisConfig} 的类型白名单（这还是白名单在起作用的正面证明）。
     */
    public static class CachedPayload {

        public String name;

        public int count;

        public List<String> tags;

        public CachedPayload() {
        }

        CachedPayload(String name, int count, List<String> tags) {
            this.name = name;
            this.count = count;
            this.tags = tags;
        }
    }
}
