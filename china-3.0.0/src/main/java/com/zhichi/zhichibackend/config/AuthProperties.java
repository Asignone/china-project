package com.zhichi.zhichibackend.config;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.List;

/**
 * 认证相关配置（{@code zhichi.auth.*}）。对应技术方案 V2.1.1 §13.1。
 *
 * <p>所有配置项都通过 {@code application.properties} 的 {@code ${ENV:default}} 占位符映射到同名环境变量
 * （{@code DEV_LOGIN_ENABLED} / {@code JWT_SECRET} / {@code JWT_TTL} …），业务代码**只读本类**，
 * 禁止散落 {@code @Value("${JWT_SECRET}")}，也禁止再起同义别名。
 *
 * <p>这里只做绑定；<b>合法性校验与密钥解码在 {@link StartupGuard}</b>，启动期一次性完成。
 * 故意不使用 {@code @Data}：避免 toString 把密钥写进日志。
 */
@Getter
@Setter
@Component
@ConfigurationProperties(prefix = "zhichi.auth")
public class AuthProperties {

    private final DevLogin devLogin = new DevLogin();

    private final Jwt jwt = new Jwt();

    private final AccountCache accountCache = new AccountCache();

    private final Sms sms = new Sms();

    private final AdminStepUp adminStepUp = new AdminStepUp();

    /** 开发登录开关（{@code zhichi.auth.dev-login.*}）。 */
    @Getter
    @Setter
    public static class DevLogin {

        /** 是否启用开发登录（由 {@code DEV_LOGIN_ENABLED} 开关决定，无环境维度）。 */
        private boolean enabled = false;

        /** 6 位固定验证码；enabled=true 时必填。 */
        private String code = "";

        /** 逗号分隔的白名单号码，允许 +86 / 0086 / 86 前缀与空格、连字符。 */
        private String whitelist = "";

        /** 已切分、去空白的原始号码列表（未规范化，规范化由 T05 PhoneNormalizer 负责）。 */
        public List<String> whitelistItems() {
            if (whitelist == null || whitelist.isBlank()) {
                return List.of();
            }
            return java.util.Arrays.stream(whitelist.split(","))
                    .map(String::trim)
                    .filter(s -> !s.isEmpty())
                    .toList();
        }
    }

    /** JWT 签发参数（{@code zhichi.auth.jwt.*}）。 */
    @Getter
    @Setter
    public static class Jwt {

        /** Base64 编码的 HS256 密钥，解码后必须 ≥32 字节。 */
        private String secret = "";

        /** Token 有效期，1m ≤ ttl ≤ 24h。 */
        private Duration ttl = Duration.ofHours(2);
    }

    /** 账号状态本地缓存（{@code zhichi.auth.account-cache.*}），语义见方案 §9.5。 */
    @Getter
    @Setter
    public static class AccountCache {

        /** 状态最大延迟即本值，1s ≤ ttl ≤ 30m。 */
        private Duration ttl = Duration.ofMinutes(5);
    }

    /** 验证码限流（{@code zhichi.auth.sms.*}），语义见方案 §7.2。 */
    @Getter
    @Setter
    public static class Sms {

        /** 同号两次签发的最小间隔，0 ≤ x ≤ 10m（0 仅供验收用例临时使用）。 */
        private Duration interval = Duration.ofSeconds(60);

        /** 同号每小时签发上限，1 ≤ x ≤ 20。 */
        private int hourlyLimit = 5;

        /** 同 IP 每小时签发上限，1 ≤ x ≤ 200。 */
        private int ipHourlyLimit = 20;
    }

    /**
     * 管理员二次验证（step-up，{@code zhichi.auth.admin-step-up.*}），语义见 V4 §14.3。
     *
     * <p>启动期硬约束（{@link StartupGuard}）：
     * <ul>
     *   <li>{@code dev-code} 与 {@code DEV_LOGIN_CODE} 相同 → 拒绝启动（SG-3，场景必须独立）。</li>
     * </ul>
     * 单一环境配置体系（W8）：是否使用开发固定码只看 {@code DEV_STEP_UP_CODE} 是否配置，
     * 不区分 dev/test/prod；本地开发配置它，部署到客户置空即走短信通道。
     * 故意不使用 {@code @Data}：避免 toString 把 dev-code 写进日志。
     */
    @Getter
    @Setter
    public static class AdminStepUp {

        /** step-up 有效期，默认 30m；1m ≤ ttl ≤ 8h。 */
        private Duration ttl = Duration.ofMinutes(30);

        /** 是否强制二次验证；默认 true。 */
        private boolean required = true;

        /**
         * 开发环境固定验证码（6 位数字）；仅手机在白名单时生效（见 AdminStepUpService）。
         * 不配置即走短信通道。
         */
        private String devCode = "";
    }
}
