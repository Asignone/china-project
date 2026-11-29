package com.zhichi.zhichibackend.common.security;

import com.zhichi.zhichibackend.config.StartupGuard;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Arrays;

/**
 * 手机号可逆加密（技术方案 V2.1.1 §8.3）。
 *
 * <p>存储格式（{@code user_identity.encrypted_value VARBINARY(512)}）：
 * <pre>[1B version][12B nonce][nB ciphertext][16B tag]   AES/GCM/NoPadding，AAD="zhichi:phone:v1"</pre>
 *
 * <p>约束：
 * <ul>
 *   <li>nonce 每次 {@link SecureRandom} 独立生成，<b>绝不复用</b>（GCM 复用 nonce 会直接破密钥）；</li>
 *   <li>解密失败（tag 不匹配 / 版本未知）只 {@code log.warn} 并返回空串，<b>不阻断登录</b>——
 *       登录只依赖 HMAC，不依赖解密；</li>
 *   <li>日志里不出现明文手机号，也不出现密文。</li>
 * </ul>
 */
@Component
public class PhoneCipher {

    private static final Logger log = LoggerFactory.getLogger(PhoneCipher.class);

    /** 当前写入版本；读端按版本分派，为后续 _V2 轮换预留 */
    private static final byte VERSION_V1 = 0x01;

    private static final int NONCE_LENGTH = 12;
    private static final int TAG_LENGTH_BITS = 128;
    private static final byte[] AAD = "zhichi:phone:v1".getBytes(StandardCharsets.UTF_8);

    private final SecretKeySpec key;
    private final SecureRandom random = new SecureRandom();

    public PhoneCipher(StartupGuard startupGuard) {
        this.key = new SecretKeySpec(startupGuard.phoneKeyBytes(), "AES");
    }

    /** @return 可直接写入 VARBINARY 的字节块；入参为 11 位规范号码 */
    public byte[] encrypt(String normalized11) {
        try {
            byte[] nonce = new byte[NONCE_LENGTH];
            random.nextBytes(nonce);

            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, key, new GCMParameterSpec(TAG_LENGTH_BITS, nonce));
            cipher.updateAAD(AAD);
            byte[] sealed = cipher.doFinal(normalized11.getBytes(StandardCharsets.UTF_8));

            return ByteBuffer.allocate(1 + NONCE_LENGTH + sealed.length)
                    .put(VERSION_V1)
                    .put(nonce)
                    .put(sealed)
                    .array();
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("手机号加密失败", e);
        }
    }

    /**
     * @return 解密后的 11 位号码；失败返回空串（调用方据此回退为空掩码），绝不抛出
     */
    public String decrypt(byte[] blob) {
        if (blob == null || blob.length < 1 + NONCE_LENGTH + TAG_LENGTH_BITS / 8) {
            return "";
        }
        byte version = blob[0];
        if (version != VERSION_V1) {
            log.warn("手机号密文版本未知，跳过解密 version={}", version);
            return "";
        }
        try {
            byte[] nonce = Arrays.copyOfRange(blob, 1, 1 + NONCE_LENGTH);
            byte[] sealed = Arrays.copyOfRange(blob, 1 + NONCE_LENGTH, blob.length);

            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(TAG_LENGTH_BITS, nonce));
            cipher.updateAAD(AAD);
            return new String(cipher.doFinal(sealed), StandardCharsets.UTF_8);
        } catch (GeneralSecurityException | RuntimeException e) {
            // tag 校验失败 / 数据被篡改：只记类型，不记内容
            log.warn("手机号解密失败 reason={}", e.getClass().getSimpleName());
            return "";
        }
    }
}
