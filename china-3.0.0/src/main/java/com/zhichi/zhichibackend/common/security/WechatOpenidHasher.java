package com.zhichi.zhichibackend.common.security;

import com.zhichi.zhichibackend.config.StartupGuard;
import org.springframework.stereotype.Component;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.HexFormat;

/**
 * 微信 openid 的 HMAC 摘要（W6-2），写入 {@code user_identity.identity_key_hash}。
 *
 * <p>与 {@link PhoneHasher} 同算法、同 pepper、同输出格式（小写 hex 64），但输入前缀固定为
 * {@code "wechat:"}——<b>前缀不同才能保证同一串字符在手机号域与微信域不会互撞</b>，
 * 也保证 {@code uk_provider_key(provider, identity_key_hash)} 的两段都有意义。
 *
 * <p>openid 是平台级用户标识，属于个人信息：落库只存摘要，明文只在请求内存中出现一次，
 * <b>不进日志、不进响应</b>（响应只回 {@code userId}）。
 */
@Component
public class WechatOpenidHasher {

    private static final String ALGORITHM = "HmacSHA256";
    private static final String PREFIX = "wechat:";

    private final SecretKeySpec key;

    public WechatOpenidHasher(StartupGuard startupGuard) {
        this.key = new SecretKeySpec(startupGuard.pepperBytes(), ALGORITHM);
    }

    public String hash(String openid) {
        if (openid == null || openid.isBlank()) {
            throw new IllegalArgumentException("openid 不能为空");
        }
        try {
            Mac mac = Mac.getInstance(ALGORITHM);
            mac.init(key);
            byte[] digest = mac.doFinal((PREFIX + openid).getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("openid 摘要计算失败", e);
        }
    }
}
