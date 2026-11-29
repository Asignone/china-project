package com.zhichi.zhichibackend.common.security;

import com.zhichi.zhichibackend.config.StartupGuard;
import org.springframework.stereotype.Component;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.HexFormat;

/**
 * 手机号 HMAC 摘要（技术方案 V2.1.1 §8.2）。
 *
 * <p>摘要输入固定为 {@code "phone:" + 11 位规范号码}，输出小写 hex 64 字符，
 * 正好匹配 {@code user_identity.identity_key_hash CHAR(64)}。
 *
 * <p>加 {@code "phone:"} 前缀是为了防止同一 pepper 在其它字段上被复用后出现跨字段撞库。
 * pepper 来自启动期已校验的配置，<b>不可轮换</b>（换则全量 hash 失配）。
 */
@Component
public class PhoneHasher {

    private static final String ALGORITHM = "HmacSHA256";
    private static final String PREFIX = "phone:";

    private final SecretKeySpec key;

    public PhoneHasher(StartupGuard startupGuard) {
        this.key = new SecretKeySpec(startupGuard.pepperBytes(), ALGORITHM);
    }

    /** @param normalized11 已由 {@link PhoneNormalizer#normalize(String)} 得出的 11 位号码 */
    public String hash(String normalized11) {
        try {
            Mac mac = Mac.getInstance(ALGORITHM);
            mac.init(key);
            byte[] digest = mac.doFinal((PREFIX + normalized11).getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (GeneralSecurityException e) {
            // JDK 必然提供 HmacSHA256；走到这里说明运行环境异常
            throw new IllegalStateException("手机号摘要计算失败", e);
        }
    }
}
