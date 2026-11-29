package com.zhichi.zhichibackend.common.auth;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.crypto.MACVerifier;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.zhichi.zhichibackend.config.StartupGuard;
import org.springframework.stereotype.Component;

import javax.crypto.spec.SecretKeySpec;
import java.text.ParseException;
import java.time.Instant;
import java.util.Date;

/**
 * JWT 验签与过期判定（R1 的核心实现）。对应技术方案 V2.1.1 §9.2。
 *
 * <p><b>判定顺序不可调换</b>：
 * <ol>
 *   <li>结构解析（三段式）；</li>
 *   <li>算法白名单（只接受 HS256，拒绝 {@code none} / RS256 混淆）；</li>
 *   <li><b>验签</b> —— 唯一的密码学判定；</li>
 *   <li>验签通过后才读取 claims，再用 {@code exp} 判过期。</li>
 * </ol>
 *
 * <p>为什么不能在验签前读 {@code exp}：Payload 是任何人都能改写并重新 Base64 的明文，
 * 攻击者可以把 {@code exp} 伪造成"已过期"，诱导服务端返回 40103 而不是 40102，
 * 从而绕过"签名错误"这一判断；反过来也能伪造未来的 {@code exp} 让过期 token 蒙混过关。
 * 因此 <b>签名错误必须是第一优先级：40102</b>，只有验签通过后才可能得到 40103。
 *
 * <p>本类不抛业务异常、不写响应、不打日志内容，只返回判定结果，便于过滤器与单测复用。
 */
@Component
public class JwtVerifier {

    /** 判定结果状态。 */
    public enum Status {
        /** 结构、算法、签名、过期、sub 全部通过。 */
        VALID,
        /** 任何一项不成立 → 40102。 */
        INVALID,
        /** 签名通过但 {@code exp <= now} → 40103。 */
        EXPIRED
    }

    /**
     * 判定结果。
     *
     * @param reason 供日志定位的短原因（不含 token 内容），如 signature / alg / expired
     */
    public record Verification(Status status, JWTClaimsSet claims, Long userId, String reason) {

        static Verification invalid(String reason) {
            return new Verification(Status.INVALID, null, null, reason);
        }

        static Verification expired(JWTClaimsSet claims, String reason) {
            return new Verification(Status.EXPIRED, claims, null, reason);
        }

        static Verification valid(JWTClaimsSet claims, long userId) {
            return new Verification(Status.VALID, claims, userId, "ok");
        }
    }

    private final SecretKeySpec key;

    public JwtVerifier(StartupGuard startupGuard) {
        this.key = new SecretKeySpec(startupGuard.jwtSecret(), "HmacSHA256");
    }

    public Verification verify(String token) {
        if (token == null || token.isBlank()) {
            return Verification.invalid("blank");
        }

        // 1) 结构：只做三段式解析，此时不校验签名，也不得读任何 claim
        SignedJWT jwt;
        try {
            jwt = SignedJWT.parse(token);
        } catch (ParseException e) {
            return Verification.invalid("parse");
        }

        // 2) 算法白名单：alg=none / RS256 等一律拒绝（防算法混淆）
        if (!JWSAlgorithm.HS256.equals(jwt.getHeader().getAlgorithm())) {
            return Verification.invalid("alg");
        }

        // 3) 验签：伪造、篡改、错误密钥全部落在这里
        boolean signatureOk;
        try {
            signatureOk = jwt.verify(new MACVerifier(key));
        } catch (JOSEException e) {
            signatureOk = false;
        }
        if (!signatureOk) {
            return Verification.invalid("signature");
        }

        // 4) 验签通过后，才允许读取 claims
        JWTClaimsSet claims;
        try {
            claims = jwt.getJWTClaimsSet();
        } catch (ParseException e) {
            return Verification.invalid("claims");
        }

        Date exp = claims.getExpirationTime();
        if (exp == null) {
            // 无 exp 的 token 无法判定生命周期，视为非法而不是"永不过期"
            return Verification.invalid("exp-missing");
        }
        // 边界：exp == now 即过期（不设时钟偏移容忍，见方案 §9.2 硬规则 4）
        if (!exp.toInstant().isAfter(Instant.now())) {
            return Verification.expired(claims, "expired");
        }

        Long userId = parseUserId(claims.getSubject());
        if (userId == null) {
            return Verification.invalid("sub");
        }
        return Verification.valid(claims, userId);
    }

    private static Long parseUserId(String subject) {
        if (subject == null || subject.isBlank()) {
            return null;
        }
        try {
            long id = Long.parseLong(subject.trim());
            return id > 0 ? id : null;
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
