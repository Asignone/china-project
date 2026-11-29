package com.zhichi.zhichibackend.common.auth;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.zhichi.zhichibackend.config.AuthProperties;
import com.zhichi.zhichibackend.config.StartupGuard;
import org.springframework.stereotype.Component;

import javax.crypto.spec.SecretKeySpec;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

/**
 * JWT 签发（HS256）。对应技术方案 V2.1.1 §9.2 / §11。
 *
 * <p>claims 固定为：{@code sub}(用户 id，字符串数字) / {@code uno}(对外编号) /
 * {@code rol}(角色码数组) / {@code tst}(是否测试账号) / {@code iat} / {@code exp} / {@code jti}。
 * 不写 {@code iss}/{@code aud}：P1 单服务、无多受众场景，多写只会增加校验面。
 *
 * <p>密钥来自 {@link StartupGuard}（启动期已解码校验，运行期只读），
 * 有效期来自 {@code zhichi.auth.jwt.ttl}，不在这里写死 2h。
 */
@Component
public class JwtIssuer {

    /**
     * 允许写入 {@code rol} 的角色码，取值域与 {@code user_role.role_code} 一致（方案 §10）。
     *
     * <p>这里是签发边界的最后一道闸：即使调用方（T09）取错了数据源，
     * 非白名单角色也发不出 token，避免"客户端可自选权限"。
     */
    private static final Set<String> ALLOWED_ROLES = Set.of("customer", "artisan", "admin");

    private final SecretKeySpec key;
    private final AuthProperties authProperties;

    public JwtIssuer(StartupGuard startupGuard, AuthProperties authProperties) {
        this.key = new SecretKeySpec(startupGuard.jwtSecret(), "HmacSHA256");
        this.authProperties = authProperties;
    }

    /**
     * @param userId   内部主键（放进 sub）
     * @param userNo   对外编号（放进 uno）
     * @param roles    角色码，<b>只能来自 {@code user_role} 表的查询结果</b>；禁止来自请求参数、
     *                 请求体或前端 {@code extra}（方案 §11 明确忽略 extra）。允许值仅
     *                 {@code customer / artisan / admin}，会统一去空白并转小写后校验
     * @param isTest   是否测试账号（放进 tst）
     * @throws IllegalArgumentException 角色为 null、空列表、含 null/空串/未知角色或重复角色
     */
    public String issue(long userId, String userNo, List<String> roles, boolean isTest) {
        Instant now = Instant.now();
        Duration ttl = authProperties.getJwt().getTtl();

        JWTClaimsSet claims = new JWTClaimsSet.Builder()
                .subject(String.valueOf(userId))
                .claim("uno", userNo)
                .claim("rol", normalizeRoles(roles))
                .claim("tst", isTest)
                .issueTime(Date.from(now))
                .expirationTime(Date.from(now.plus(ttl)))
                .jwtID(UUID.randomUUID().toString())
                .build();

        SignedJWT jwt = new SignedJWT(new JWSHeader(JWSAlgorithm.HS256), claims);
        try {
            jwt.sign(new MACSigner(key));
        } catch (JOSEException e) {
            // 密钥已在启动期校验为 ≥32 字节，这里只可能是运行时环境被破坏，按服务端错误抛出
            throw new IllegalStateException("JWT 签发失败", e);
        }
        return jwt.serialize();
    }

    /** 供登录响应计算 {@code expiresIn}（秒），避免调用方自己换算。 */
    public long expiresInSeconds() {
        return authProperties.getJwt().getTtl().toSeconds();
    }

    /**
     * 角色规范化 + 白名单校验。任一不合法直接抛出，<b>不做静默过滤/去重</b>——
     * 静默处理会把"数据源写错"掩盖成"用户权限变少"，排查成本远高于启动即报错。
     */
    private static List<String> normalizeRoles(List<String> roles) {
        if (roles == null) {
            throw new IllegalArgumentException("角色列表不能为 null");
        }
        if (roles.isEmpty()) {
            throw new IllegalArgumentException("角色列表不能为空");
        }
        Set<String> normalized = new LinkedHashSet<>();
        for (String raw : roles) {
            if (raw == null) {
                throw new IllegalArgumentException("角色不能为 null");
            }
            String role = raw.trim().toLowerCase(Locale.ROOT);
            if (role.isEmpty()) {
                throw new IllegalArgumentException("角色不能为空字符串");
            }
            if (!ALLOWED_ROLES.contains(role)) {
                throw new IllegalArgumentException("非法角色：" + role + "（仅允许 " + ALLOWED_ROLES + "）");
            }
            if (!normalized.add(role)) {
                throw new IllegalArgumentException("角色重复：" + role);
            }
        }
        return List.copyOf(normalized);
    }
}
