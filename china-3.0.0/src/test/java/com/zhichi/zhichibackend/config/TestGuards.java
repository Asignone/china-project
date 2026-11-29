package com.zhichi.zhichibackend.config;

import org.springframework.mock.env.MockEnvironment;

import java.util.Base64;

/**
 * 单测专用夹具：构造一个能通过 {@link StartupGuard} 校验的配置组合。
 *
 * <p>为什么需要它：{@code StartupGuard.validate()} 是包级私有方法（{@code @PostConstruct}），
 * 只有同包测试能调用；而 {@code PhoneHasher} / {@code PhoneCipher} 又依赖它解码后的密钥字节。
 * 把构造逻辑收在这里，避免每个测试各写一份 Base64 常量（写错一处就变成"测试通过但线上拒启"）。
 *
 * <p>单一环境配置体系（W8）：不再区分 dev/test/prod，本类也不再提供"生产配置"夹具。
 * {@code StartupGuard} 只校验与运行环境无关的配置正确性（密钥长度/格式、开发登录白名单、
 * step-up 参数等）。
 *
 * <p><b>这里的密钥是测试向量，只存在于 test scope</b>，与 {@code .env}、真实密钥无关。
 */
public final class TestGuards {

    /** 48 字节：满足 HS256 / HMAC ≥32 字节要求。 */
    public static final String JWT_SECRET_B64 = base64(48);

    /** 48 字节：pepper ≥32 字节。 */
    public static final String PEPPER_B64 = base64(48);

    /** 恰好 32 字节：AES-256。 */
    public static final String PHONE_KEY_B64 = base64(32);

    private TestGuards() {
    }

    /** 生成合法配置（密钥齐全、开发登录关闭、step-up 默认值）。 */
    public static AuthProperties auth() {
        AuthProperties auth = new AuthProperties();
        auth.getJwt().setSecret(JWT_SECRET_B64);
        return auth;
    }

    /** 通过校验的守卫。 */
    public static StartupGuard guard(AuthProperties auth) {
        PiiProperties pii = new PiiProperties();
        pii.setPepper(PEPPER_B64);
        pii.setPhoneKeyV1(PHONE_KEY_B64);

        CorsProperties cors = new CorsProperties();
        cors.setAllowedOrigins("http://localhost:5173");

        SmsProperties sms = new SmsProperties();
        sms.setProvider("mock");

        ContentProperties content = new ContentProperties();

        MockEnvironment environment = new MockEnvironment();

        StartupGuard guard = new StartupGuard(auth, pii, content, cors, sms);
        guard.validate();
        return guard;
    }

    /**
     * 全参数版本：用于需要自定义某项配置的用例。
     */
    public static StartupGuard guard(AuthProperties auth,
                                     PiiProperties pii,
                                     ContentProperties content,
                                     CorsProperties cors,
                                     SmsProperties sms) {
        StartupGuard guard = new StartupGuard(auth, pii, content, cors, sms);
        guard.validate();
        return guard;
    }

    /** 合法 PII 配置（pepper + phone key 齐全），供需要自建 Environment 的用例复用。 */
    public static PiiProperties pii() {
        PiiProperties pii = new PiiProperties();
        pii.setPepper(PEPPER_B64);
        pii.setPhoneKeyV1(PHONE_KEY_B64);
        return pii;
    }

    private static String base64(int bytes) {
        byte[] data = new byte[bytes];
        for (int i = 0; i < bytes; i++) {
            data[i] = (byte) ('a' + (i % 26));
        }
        return Base64.getEncoder().encodeToString(data);
    }
}
