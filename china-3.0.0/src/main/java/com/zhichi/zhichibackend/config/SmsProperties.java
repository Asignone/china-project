package com.zhichi.zhichibackend.config;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Locale;

/**
 * 短信通道配置（W5 Stage 1，{@code zhichi.sms.*}）。
 *
 * <p>与 {@link AuthProperties.Sms}（{@code zhichi.auth.sms.*}，验证码频控参数）是<b>两件事</b>：
 * 前者决定"用哪家通道发"，后者决定"多久允许发一次"。命名相近，不要混用。
 *
 * <p>单一环境配置体系（W8）：本轮只允许 {@code mock}，真实服务商接入时改 {@code SMS_PROVIDER}
 * 配置值即可，无需切换 Profile。真实服务商接入需要签名、模板与密钥，属外部依赖，
 * 未获授权前不得出现在代码里。
 */
@Getter
@Setter
@Component
@ConfigurationProperties(prefix = "zhichi.sms")
public class SmsProperties {

    /** 通道标识：{@code mock}（本轮唯一支持值）。 */
    private String provider = "mock";

    /** 本轮支持的服务商标识（新增实现时同步此清单与 StartupGuard 文案）。 */
    public static List<String> supportedProviders() {
        return List.of("mock");
    }

    public String normalizedProvider() {
        return provider == null ? "" : provider.trim().toLowerCase(Locale.ROOT);
    }
}
