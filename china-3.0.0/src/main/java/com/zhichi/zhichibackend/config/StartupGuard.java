package com.zhichi.zhichibackend.config;

import com.zhichi.zhichibackend.common.security.PhoneNormalizer;
import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;

/**
 * 启动守卫：配置合法性校验 + 密钥解码 + 指纹日志（技术方案 V2.1.1 §13.2 / §13.4 / §13.5）。
 *
 * <p><b>校验时机</b>：{@code @PostConstruct}，即 Bean 初始化期，早于 Web 容器开始接收请求。
 * 为什么不用 {@code ApplicationRunner}：那时 Tomcat 已监听端口、可以接请求，
 * 属于"启动成功后再退出"的窗口，不是真正的 fail-fast。
 *
 * <p><b>校验口径（不可放宽）</b>：
 * <ul>
 *   <li>Base64 用严格解码器，长度只看<b>解码后的字节数</b>，与配置字符串长度无关</li>
 *   <li>{@code JWT_SECRET} ≥32 字节、{@code PII_PEPPER} ≥32 字节、{@code PHONE_ENCRYPTION_KEY_V1} 恰好 32 字节</li>
 *   <li>任一缺失/非法 → 拒绝启动，<b>不使用随机密钥、不外置默认值</b></li>
 * </ul>
 *
 * <p>单一环境配置体系（W8）：本类<b>不再做 dev/test/prod 环境判定</b>。
 * 安全后门（开发登录 / Mock 支付 / Mock 微信 / 测试数据直访）是否启用，完全由各自的配置开关
 * （{@code DEV_LOGIN_ENABLED} / {@code PAYMENT_MOCK_ENABLED} / {@code WECHAT_MOCK_ENABLED} /
 * {@code CONTENT_ALLOW_TEST_DIRECT_ACCESS}）决定。本类只保留"与运行环境无关"的配置正确性校验，
 * 包括密钥长度/格式、开发登录启用时的验证码与白名单合法性、step-up 参数与 TTL 区间、频控区间等。
 *
 * <p>本类同时把解码后的密钥缓存下来供后续 T09/T10 使用：解码只发生一次，
 * 运行期只读，避免每请求重复解码与重复校验。
 */
@Component
public class StartupGuard {

    private static final Logger log = LoggerFactory.getLogger(StartupGuard.class);

    /** HS256 要求的下限（Nimbus MACVerifier 也会拒绝更短的密钥）。 */
    private static final int MIN_SECRET_BYTES = 32;

    /** AES-256 的固定密钥长度。 */
    private static final int PHONE_KEY_BYTES = 32;

    private static final Duration TTL_MIN = Duration.ofMinutes(1);
    private static final Duration TTL_MAX = Duration.ofHours(24);
    private static final Duration CACHE_TTL_MIN = Duration.ofSeconds(1);
    private static final Duration CACHE_TTL_MAX = Duration.ofMinutes(30);
    private static final Duration SMS_INTERVAL_MAX = Duration.ofMinutes(10);
    /** step-up 有效期：1m–8h（§5.4 默认 30m）。 */
    private static final Duration STEP_UP_TTL_MIN = Duration.ofMinutes(1);
    private static final Duration STEP_UP_TTL_MAX = Duration.ofHours(8);

    /** 直映射环境变量：存在时优先级高于 .env，容易造成"改了 .env 不生效"的困惑。 */
    private static final List<String> DIRECT_ENV_KEYS = List.of(
            "ZHICHI_AUTH_JWT_SECRET", "ZHICHI_PII_PEPPER", "ZHICHI_AUTH_DEV_LOGIN_ENABLED");

    private final AuthProperties auth;
    private final PiiProperties pii;
    private final ContentProperties content;
    private final CorsProperties cors;
    private final SmsProperties sms;

    private byte[] jwtSecret;
    private byte[] pepper;
    private byte[] phoneKey;

    public StartupGuard(AuthProperties auth, PiiProperties pii,
                        ContentProperties content, CorsProperties cors,
                        SmsProperties sms) {
        this.auth = auth;
        this.pii = pii;
        this.content = content;
        this.cors = cors;
        this.sms = sms;
    }

    @PostConstruct
    void validate() {
        List<String> errors = new ArrayList<>();

        jwtSecret = decode("JWT_SECRET", "zhichi.auth.jwt.secret", auth.getJwt().getSecret(),
                MIN_SECRET_BYTES, false, errors);
        pepper = decode("PII_PEPPER", "zhichi.pii.pepper", pii.getPepper(),
                MIN_SECRET_BYTES, false, errors);
        phoneKey = decode("PHONE_ENCRYPTION_KEY_V1", "zhichi.pii.phone-key-v1", pii.getPhoneKeyV1(),
                PHONE_KEY_BYTES, true, errors);

        checkRange("zhichi.auth.jwt.ttl", auth.getJwt().getTtl(), TTL_MIN, TTL_MAX, errors);
        checkRange("zhichi.auth.account-cache.ttl", auth.getAccountCache().getTtl(),
                CACHE_TTL_MIN, CACHE_TTL_MAX, errors);
        checkRange("zhichi.auth.sms.interval", auth.getSms().getInterval(),
                Duration.ZERO, SMS_INTERVAL_MAX, errors);
        checkIntRange("zhichi.auth.sms.hourly-limit", auth.getSms().getHourlyLimit(), 1, 20, errors);
        checkIntRange("zhichi.auth.sms.ip-hourly-limit", auth.getSms().getIpHourlyLimit(), 1, 200, errors);

        // ---------- T0-6 管理员 step-up：SG-3 + TTL 区间 ----------
        AuthProperties.AdminStepUp stepUp = auth.getAdminStepUp();
        checkRange("zhichi.auth.admin-step-up.ttl", stepUp.getTtl(), STEP_UP_TTL_MIN, STEP_UP_TTL_MAX, errors);

        String stepUpCode = stepUp.getDevCode();
        boolean hasStepUpCode = stepUpCode != null && !stepUpCode.isBlank();
        if (hasStepUpCode && !stepUpCode.matches("\\d{6}")) {
            errors.add("DEV_STEP_UP_CODE 不是 6 位数字（zhichi.auth.admin-step-up.dev-code）");
        }
        // SG-3：开发码不得与登录码相同——相同即意味着"一次登录码可同时用于提权"，
        // 两个场景的隔离会被人为抹平，属于必须拒绝启动的配置错误（任何配置下都拦）。
        String loginCode = auth.getDevLogin().getCode();
        if (hasStepUpCode && loginCode != null && !loginCode.isBlank() && stepUpCode.equals(loginCode)) {
            errors.add("SG-3：DEV_STEP_UP_CODE 不得与 DEV_LOGIN_CODE 相同（场景必须独立）");
        }

        if (auth.getDevLogin().isEnabled()) {
            String code = auth.getDevLogin().getCode();
            if (code == null || !code.matches("\\d{6}")) {
                errors.add("开发登录已启用，但 DEV_LOGIN_CODE 不是 6 位数字（zhichi.auth.dev-login.code）");
            }
            List<String> items = auth.getDevLogin().whitelistItems();
            if (items.isEmpty()) {
                errors.add("开发登录已启用，但 DEV_LOGIN_WHITELIST 为空（zhichi.auth.dev-login.whitelist）");
            } else {
                for (int i = 0; i < items.size(); i++) {
                    // 只报序号，不回报号码本身，避免日志出现手机号
                    if (!looksLikeDomesticMobile(items.get(i))) {
                        errors.add("开发登录白名单第 " + (i + 1) + " 项不是合法手机号（仅报序号，不回显号码）");
                    }
                }
            }
        }

        // ---------- 短信通道 ----------
        String provider = sms.normalizedProvider();
        if (provider.isEmpty()) {
            errors.add("SMS_PROVIDER 未配置（zhichi.sms.provider）");
        } else if (!SmsProperties.supportedProviders().contains(provider)) {
            errors.add("SMS_PROVIDER=" + provider + " 尚未实现（当前仅支持 "
                    + String.join(" / ", SmsProperties.supportedProviders()) + "）");
        }

        if (!errors.isEmpty()) {
            errors.forEach(e -> log.error("启动中止：{}", e));
            throw new IllegalStateException("P1 配置校验失败 " + errors.size() + " 项：" + String.join("；", errors));
        }

        warnDirectEnvOverrides();
        logFingerprint();
    }

    /** HS256 签名/验签密钥（32+ 字节）。 */
    public byte[] jwtSecret() {
        return jwtSecret.clone();
    }

    /** HMAC-SHA256 的 pepper（32+ 字节）。 */
    public byte[] pepperBytes() {
        return pepper.clone();
    }

    /** AES-256-GCM 数据密钥（32 字节）。 */
    public byte[] phoneKeyBytes() {
        return phoneKey.clone();
    }

    // ------------------------------------------------------------------ 内部实现

    /**
     * 严格 Base64 解码 + 字节长度校验。
     *
     * @param exact true=必须恰好 targetBytes；false=必须 ≥ targetBytes
     */
    private byte[] decode(String envName, String propertyName, String value,
                          int targetBytes, boolean exact, List<String> errors) {
        if (value == null || value.isBlank()) {
            errors.add(envName + " 未配置（" + propertyName + "）");
            return null;
        }
        byte[] bytes;
        try {
            // 严格解码器：拒绝非法字符与空白；不使用 MIME / URL 解码器
            bytes = Base64.getDecoder().decode(value.trim());
        } catch (IllegalArgumentException e) {
            errors.add(envName + " 不是合法 Base64");
            return null;
        }
        if (exact && bytes.length != targetBytes) {
            errors.add(envName + " 校验失败：解码后 " + bytes.length + " 字节，要求 ==" + targetBytes);
            return null;
        }
        if (!exact && bytes.length < targetBytes) {
            errors.add(envName + " 校验失败：解码后 " + bytes.length + " 字节，要求 >=" + targetBytes);
            return null;
        }
        return bytes;
    }

    private void checkRange(String name, Duration value, Duration min, Duration max, List<String> errors) {
        if (value == null) {
            errors.add(name + " 未配置");
            return;
        }
        if (value.compareTo(min) < 0 || value.compareTo(max) > 0) {
            errors.add(name + " 越界：" + value + "（要求 " + min + "–" + max + "）");
        }
    }

    private void checkIntRange(String name, int value, int min, int max, List<String> errors) {
        if (value < min || value > max) {
            errors.add(name + " 越界：" + value + "（要求 " + min + "–" + max + "）");
        }
    }

    /**
     * 白名单号码校验：直接复用 {@link PhoneNormalizer}（方案 §8.1 的唯一实现）。
     *
     * <p>T02 曾在此处放过一份"语法级"临时实现，T05/T09 落地后已改为调用正式规范化器，
     * 避免同一规则存在两份实现（两份必然漂移）。
     */
    private static boolean looksLikeDomesticMobile(String raw) {
        return PhoneNormalizer.normalize(raw) != null;
    }

    private void warnDirectEnvOverrides() {
        List<String> present = DIRECT_ENV_KEYS.stream()
                .filter(k -> System.getenv(k) != null)
                .toList();
        if (!present.isEmpty()) {
            log.warn("检测到直映射环境变量 {}，其优先级高于 .env；请统一只用 JWT_SECRET / PII_PEPPER / DEV_LOGIN_ENABLED", present);
        }
    }

    /** 指纹日志：只输出字节数与 SHA-256 前 8 位，可判定来源，无法反推密钥。 */
    private void logFingerprint() {
        log.info("auth config: devLogin={} ttl={} jwtSecret(bytes={},fp={}) pepper(bytes={},fp={}) "
                        + "phoneKey(bytes={},fp={}) whitelist={} cacheTtl={} smsInterval={} smsHourly={} "
                        + "smsIpHourly={} allowTestDirectAccess={} stepUpTtl={} stepUpRequired={} stepUpDevCode={}",
                auth.getDevLogin().isEnabled(), auth.getJwt().getTtl(),
                jwtSecret.length, fingerprint(jwtSecret),
                pepper.length, fingerprint(pepper),
                phoneKey.length, fingerprint(phoneKey),
                auth.getDevLogin().whitelistItems().size(),
                auth.getAccountCache().getTtl(),
                auth.getSms().getInterval(), auth.getSms().getHourlyLimit(), auth.getSms().getIpHourlyLimit(),
                content.isAllowTestDirectAccess(),
                auth.getAdminStepUp().getTtl(), auth.getAdminStepUp().isRequired(),
                // 只输出"是否配置了开发码"，绝不输出码值
                auth.getAdminStepUp().getDevCode() != null && !auth.getAdminStepUp().getDevCode().isBlank());

        // 可观测项（不含任何密钥/来源明细之外的敏感值）
        log.info("deploy config: corsOrigins={} smsProvider={} smsRealDelivery={}",
                cors.origins().size(), sms.normalizedProvider(),
                !"mock".equals(sms.normalizedProvider()));
    }

    private static String fingerprint(byte[] bytes) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(bytes);
            StringBuilder sb = new StringBuilder(8);
            for (int i = 0; i < 4; i++) {
                sb.append(String.format("%02x", digest[i]));
            }
            return sb.toString();
        } catch (NoSuchAlgorithmException e) {
            // JDK 必然提供 SHA-256；退化时不输出指纹，绝不输出密钥本身
            return "n/a";
        }
    }
}
