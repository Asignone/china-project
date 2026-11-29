package com.zhichi.zhichibackend.module.auth.service;

import com.zhichi.zhichibackend.common.exception.BizException;
import com.zhichi.zhichibackend.common.exception.ErrorCode;
import com.zhichi.zhichibackend.common.security.PhoneNormalizer;
import com.zhichi.zhichibackend.config.AuthProperties;
import org.springframework.stereotype.Component;

import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 开发登录闸门（技术方案 V2.1.1 §5.1 ① ③ / §13）。
 *
 * <p>它只回答"开发固定码通道是否启用"，以及"这个号码能不能用开发固定码"。
 * 短信通道由 {@code SmsCodeService} 负责，两条通路的准入由 {@code AuthService}
 * 按 {@link #fixedCodeEnabled()} 分流。
 *
 * <p>单一环境配置体系（W8）：不再区分 dev/test/prod。固定码通道是否启用，
 * 完全由 {@code DEV_LOGIN_ENABLED} 一个开关决定——本地开发置 true，部署到客户时置 false，
 * 只改配置值、不切换 Profile。
 *
 * <p>白名单在构造期用 {@link PhoneNormalizer} 归一，因此 {@code +86 138-0000-0001} 这类写法
 * 与 {@code 13800000001} 等价。判定发生在<b>服务端</b>，与前端任何标志无关。
 */
@Component
public class DevLoginGuard {

    private final AuthProperties authProperties;
    private final Set<String> whitelist;

    public DevLoginGuard(AuthProperties authProperties) {
        this.authProperties = authProperties;
        this.whitelist = authProperties.getDevLogin().whitelistItems().stream()
                .map(PhoneNormalizer::normalize)
                .filter(Objects::nonNull)
                .collect(Collectors.toUnmodifiableSet());
    }

    /**
     * 开发固定码通道是否启用（仅看 {@code DEV_LOGIN_ENABLED} 开关）。
     *
     * <p>这是"固定码会不会进入本次登录"的唯一开关：返回 false 时一律走随机码 + 短信通道。
     */
    public boolean fixedCodeEnabled() {
        return authProperties.getDevLogin().isEnabled();
    }

    /** 号码不在白名单 → 40303（入参必须是已规范化的 11 位） */
    public void ensureAllowed(String normalized11) {
        if (!whitelist.contains(normalized11)) {
            throw new BizException(ErrorCode.PHONE_NOT_ALLOWED);
        }
    }

    /** dev 固定验证码；只有 {@link #fixedCodeEnabled()} 为 true 时调用方才会走到这里 */
    public String fixedCode() {
        return authProperties.getDevLogin().getCode();
    }
}
