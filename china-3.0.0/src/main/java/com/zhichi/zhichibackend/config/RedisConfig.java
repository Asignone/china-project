package com.zhichi.zhichibackend.config;

import com.fasterxml.jackson.annotation.JsonTypeInfo;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.serializer.GenericJacksonJsonRedisSerializer;
import org.springframework.data.redis.serializer.RedisSerializer;
import org.springframework.data.redis.serializer.StringRedisSerializer;
import tools.jackson.databind.DefaultTyping;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.jsontype.BasicPolymorphicTypeValidator;
import tools.jackson.databind.jsontype.PolymorphicTypeValidator;

/**
 * Redis 基础设施装配（本轮只补基础设施，不承载任何业务缓存）。
 *
 * <h2>为什么不自己建连接工厂</h2>
 * 连接工厂（Lettuce）由 Spring Boot 的 {@code RedisAutoConfiguration} 按
 * {@code spring.data.redis.*} 自动创建；本类只<b>注入</b>它。自己 {@code new
 * LettuceConnectionFactory(...)} 会把地址、密码、超时又写死一份，迁移云 Redis 时就变成改代码。
 *
 * <h2>两个模板的分工</h2>
 * <ul>
 *   <li>{@code StringRedisTemplate}：Boot 自动装配（本类不重复定义）。字符串、计数器、简单键值，
 *       值就是原始字节，{@code INCR} 这类服务端命令只对它成立。</li>
 *   <li>{@code RedisTemplate<String, Object>}：本类定义。值的读写走 JSON，供业务对象缓存用。</li>
 * </ul>
 * 本类定义的 Bean 名刻意保持为 {@code redisTemplate}：Boot 用
 * {@code @ConditionalOnMissingBean(name = "redisTemplate")} 判断，同名即让默认的
 * {@code RedisTemplate<Object, Object>}（JDK 序列化）退避，避免容器里同时存在两个
 * {@code RedisTemplate} 导致按类型注入歧义。
 *
 * <h2>序列化器</h2>
 * Key / HashKey 用 {@link StringRedisSerializer}（Redis 里可读、可用 redis-cli 直接查）；
 * Value / HashValue 用 JSON。选 {@link GenericJacksonJsonRedisSerializer} 而不是 JDK 序列化，
 * 原因：JDK 序列化不可读、跨语言不可用、且是一个众所周知的 RCE 面。
 *
 * <h2>JSON 多态类型安全（关键决策）</h2>
 * 泛型 {@code RedisTemplate<String, Object>} 读回来必须是原类型，因此必须写入类型提示
 * （JSON 里的 {@code @class}）。而"任意类型都允许"正是 Jackson 反序列化漏洞的入口
 * （攻击者往 Redis 写一条 {@code @class} 指向 gadget 类的值就可能触发链式利用；能写 Redis
 * 的人不一定能执行代码，这个边界必须守住）。所以这里<b>显式传白名单校验器</b>
 * {@link BasicPolymorphicTypeValidator}，只放行：
 * <ul>
 *   <li>{@code com.zhichi.zhichibackend.} —— 本项目自己的类；</li>
 *   <li>{@code java.util.} / {@code java.time.} / {@code java.math.} —— 集合、时间、金额；</li>
 *   <li>数组（{@code allowIfSubTypeIsArray()}）。</li>
 * </ul>
 * 其余一律拒绝并抛 {@code SerializationException}（不会静默返回 null）。新增可缓存的类型
 * 若在别的包下，必须显式加进 {@link #TRUSTED_TYPE_PREFIXES}——这是有意的摩擦，不是遗漏。
 *
 * <p>反序列化目标类型由 {@code @class} 决定，而类型提示只写给"非 final 类型 + record"
 * （{@link DefaultTyping#NON_FINAL_AND_RECORDS}）。也就是说：普通类、{@code record} 都能原样
 * 读回；只有 <b>final 的普通类</b>会退化成 {@code LinkedHashMap}。本项目 VO 是 Lombok
 * {@code @Data}（非 final），DTO 是 {@code record}，两者都在覆盖范围内。
 *
 * <p>另：{@code FAIL_ON_UNKNOWN_PROPERTIES} 关闭。缓存里留着上一版 DTO 的字段是常态，
 * 因为多发一个字段就让整次读取失败不合理；少字段仍按默认值处理。
 */
@Configuration
public class RedisConfig {

    /** {@code @class} 之外的第二个安全边界：允许出现在类型提示里的类名前缀。 */
    private static final String[] TRUSTED_TYPE_PREFIXES = {
            "com.zhichi.zhichibackend.",
            "java.util.",
            "java.time.",
            "java.math."
    };

    /**
     * 业务对象用的 JSON 模板。
     *
     * @param connectionFactory  Boot 自动装配的 Lettuce 连接工厂（本类不新建）
     * @param jsonMapperBuilder Boot 暴露的 {@code JsonMapper.Builder}（prototype，已套用
     *                          {@code spring.jackson.*} 与全部 {@code JsonMapperBuilderCustomizer}）。
     *                          用它而不是 {@code JsonMapper.builder()}，是为了让缓存里的
     *                          时间/字段输出格式与 HTTP 响应完全一致；它是 prototype，
     *                          在副本上加默认类型不会污染 HTTP 用的那个 {@code @Primary JsonMapper}。
     */
    @Bean
    public RedisTemplate<String, Object> redisTemplate(RedisConnectionFactory connectionFactory,
                                                       JsonMapper.Builder jsonMapperBuilder) {
        JsonMapper redisJsonMapper = jsonMapperBuilder
                // 非 final 类型 + record 才写类型提示；基本类型/字符串这类 final 类型保持裸值。
                // As.PROPERTY 显式指定：Jackson 3 两参重载默认是 WRAPPER_ARRAY（["类名",{...}]），
                // 这里要的是 {"@class":"...", ...}——redis-cli 里一眼能看出是什么类型，
                // 也和 Spring Data Redis 自己的 GenericJacksonJsonRedisSerializer 约定一致。
                .activateDefaultTyping(typeValidator(), DefaultTyping.NON_FINAL_AND_RECORDS,
                        JsonTypeInfo.As.PROPERTY)
                .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
                .build();

        RedisSerializer<Object> valueSerializer = new GenericJacksonJsonRedisSerializer(redisJsonMapper);
        StringRedisSerializer keySerializer = new StringRedisSerializer();

        RedisTemplate<String, Object> template = new RedisTemplate<>();
        template.setConnectionFactory(connectionFactory);
        template.setKeySerializer(keySerializer);
        template.setHashKeySerializer(keySerializer);
        template.setValueSerializer(valueSerializer);
        template.setHashValueSerializer(valueSerializer);
        // 兜底：任何没有显式设置序列化器的操作（如 opsForValue().multiGet 内部路径、
        // 未来新增的 opsForXxx）都不会回落到 JDK 序列化——默认值本身就是 JSON
        template.setDefaultSerializer(valueSerializer);
        template.afterPropertiesSet();
        return template;
    }

    /**
     * 反序列化白名单校验器。空构建器的语义是"只要没被 allow 命中就拒绝"，
     * 所以这里不需要写 deny 规则。
     */
    static PolymorphicTypeValidator typeValidator() {
        BasicPolymorphicTypeValidator.Builder builder = BasicPolymorphicTypeValidator.builder();
        for (String prefix : TRUSTED_TYPE_PREFIXES) {
            builder.allowIfSubType(prefix);
        }
        return builder.allowIfSubTypeIsArray().build();
    }
}
