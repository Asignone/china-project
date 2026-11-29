package com.zhichi.zhichibackend.config;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * 微信小程序登录配置（W6-2，{@code zhichi.wechat.*}）。
 *
 * <p><b>三条边界</b>：
 * <ol>
 *   <li>appid / secret 只从环境变量注入，<b>不写进仓库</b>（与 JWT/PII 密钥同口径）；</li>
 *   <li>{@code mock-enabled} 只服务本地/隔离验收：单一环境配置体系（W8）下默认 false，
 *       是否允许 Mock 只看 {@code WECHAT_MOCK_ENABLED} 开关，不区分环境；</li>
 *   <li>缺凭据 ≠ 启动失败：可能暂不开放微信登录，此时返回 503/50203，
 *       而不是让进程起不来或悄悄用 Mock 顶上。</li>
 * </ol>
 */
@Getter
@Setter
@Component
@ConfigurationProperties(prefix = "zhichi.wechat")
public class WechatProperties {

    /** 小程序 appid；空表示未接入。 */
    private String appid = "";

    /** 小程序 appsecret；空表示未接入。<b>禁止打印、禁止回显</b>。 */
    private String secret = "";

    /**
     * 是否允许 Mock 会话通道（由 {@code WECHAT_MOCK_ENABLED} 开关决定，无环境维度）。
     *
     * <p>Mock 通道不调用微信接口，只认 {@code mock:<openid>} 形式的 code，
     * 用于本地与隔离库验收；它 {@code deliversRealSession()=false}。
     */
    private boolean mockEnabled = false;

    /** 调用微信 jscode2session 的超时（毫秒）。 */
    private int timeoutMs = 5000;

    /** 凭据是否齐备（两者都非空白才算）。 */
    public boolean hasCredentials() {
        return appid != null && !appid.isBlank() && secret != null && !secret.isBlank();
    }
}
