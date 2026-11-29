package com.zhichi.zhichibackend.common.auth;

import com.nimbusds.jwt.JWTClaimsSet;
import com.zhichi.zhichibackend.common.exception.ErrorCode;
import com.zhichi.zhichibackend.config.RestAuthenticationEntryPoint;
import com.zhichi.zhichibackend.config.SecurityPaths;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.security.web.authentication.WebAuthenticationDetailsSource;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * 自建 JWT 认证过滤器（技术方案 V2.1.1 §9.2）。
 *
 * <p>为什么不用 {@code oauth2ResourceServer()}：它的 Bearer 过滤器会给所有路径上的失效 token
 * 直接写 401，包括 permitAll 的公开接口，与 Q2 决策冲突。这里自行分流：
 *
 * <table border="1">
 *   <tr><th>路径类别</th><th>token 有效</th><th>token 无效/过期</th></tr>
 *   <tr><td>PUBLIC</td><td>建立上下文（<b>不查库</b>）</td><td>清上下文、<b>匿名放行</b>，绝不写响应</td></tr>
 *   <tr><td>OPTIONAL_AUTH</td><td>查账号状态，通过则建立上下文</td><td>匿名放行（不写响应）</td></tr>
 *   <tr><td>PROTECTED</td><td>查账号状态，通过则建立上下文</td><td>40102 / 40103 / 40105，由 EntryPoint 写响应</td></tr>
 * </table>
 *
 * <p><b>W6-0.2 新增第 4 步（JWT 单 token 吊销）</b>：验签与 {@code exp} 通过之后、账号状态之前，
 * 对<b>非 PUBLIC</b> 路径查一次 {@code revoked_token}（jti 黑名单）：
 * 命中 → {@code 40102}；查询失败 → {@code 50000/500}（fail-closed，不放行也不伪装成凭证失效）。
 * 顺序不可挪动：吊销检查必须在<b>验签之后</b>（否则任何人拿伪造 jti 就能打库），
 * 也必须在 <b>{@code exp} 之后</b>（过期 token 本就 40103，不必为它多查一次）。
 * PUBLIC 路径仍然不查库——公开页不能因为鉴权依赖故障而不可用。
 *
 * <p>无 Authorization 头时一律放行，交给授权阶段决定是否返回 40101（保证"未携带 token"与
 * "token 不可用"两种语义可区分）。
 *
 * <p>本过滤器只做认证，不做授权：角色是否足够由 {@code AuthorizationFilter} 判定（403/40301）。
 */
@Component
public class JwtAuthenticationFilter extends OncePerRequestFilter {

    private static final Logger log = LoggerFactory.getLogger(JwtAuthenticationFilter.class);

    private static final String BEARER_PREFIX = "Bearer ";

    private final JwtVerifier verifier;
    private final RevokedTokenChecker revocationChecker;
    private final AccountStatusStore accountStatusStore;
    private final RestAuthenticationEntryPoint authenticationEntryPoint;

    public JwtAuthenticationFilter(JwtVerifier verifier,
                                   RevokedTokenChecker revocationChecker,
                                   AccountStatusStore accountStatusStore,
                                   RestAuthenticationEntryPoint authenticationEntryPoint) {
        this.verifier = verifier;
        this.revocationChecker = revocationChecker;
        this.accountStatusStore = accountStatusStore;
        this.authenticationEntryPoint = authenticationEntryPoint;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        String header = request.getHeader(HttpHeaders.AUTHORIZATION);

        // 1) 没带凭证：不建立上下文，也不拦截（受保护路径由 AuthorizationFilter 交 EntryPoint → 40101）
        if (header == null || header.isBlank()) {
            filterChain.doFilter(request, response);
            return;
        }

        // 2) 带了但不是 Bearer：按"凭证不可用"处理（方案 B-05 要求 40102，而不是 40101）
        //    scheme 大小写不敏感，与 RFC 7235 一致
        if (!header.regionMatches(true, 0, BEARER_PREFIX, 0, BEARER_PREFIX.length())) {
            reject(request, response, filterChain, ErrorCode.TOKEN_INVALID, "scheme");
            return;
        }
        String token = header.substring(BEARER_PREFIX.length()).trim();
        if (token.isEmpty()) {
            reject(request, response, filterChain, ErrorCode.TOKEN_INVALID, "empty");
            return;
        }

        // 3) 验签 + 过期判定（顺序在 JwtVerifier 内固定：结构 → 算法 → 验签 → exp）
        JwtVerifier.Verification verification = verifier.verify(token);

        if (verification.status() == JwtVerifier.Status.INVALID) {
            reject(request, response, filterChain, ErrorCode.TOKEN_INVALID, verification.reason());
            return;
        }
        if (verification.status() == JwtVerifier.Status.EXPIRED) {
            reject(request, response, filterChain, ErrorCode.TOKEN_EXPIRED, verification.reason());
            return;
        }

        // 4) 吊销判定（W6-0.2 / 方案 C1）：必须排在"验签 + exp"之后。
        //    顺序理由与设计文档 §4.2 一致：
        //      ① 验签在前 → 伪造 jti 无法触发数据库查询（不给未认证方放大器的机会）；
        //      ② exp 在前 → 过期 token 本来就要 40103，没必要为它查一次库。
        //    PUBLIC 路径**不查**（保持"公开链路不拖库"的既有约束，见类注释表格）。
        if (!SecurityPaths.isPublic(request)) {
            RevokedTokenChecker.Result revocation = revocationChecker.check(verification.claims().getJWTID());
            if (revocation == RevokedTokenChecker.Result.REVOKED) {
                reject(request, response, filterChain, ErrorCode.TOKEN_INVALID, "revoked");
                return;
            }
            if (revocation == RevokedTokenChecker.Result.UNAVAILABLE) {
                // fail-closed：无法判定时既不放行、也不伪装成"凭证失效"（40102 会误导客户端强制重登）
                failClosed(request, response);
                return;
            }
        }

        // 5) token 有效：公开接口不查库（公开链路不应被鉴权拖库），其余查账号状态
        if (!SecurityPaths.isPublic(request) && !accountStatusStore.isActive(verification.userId())) {
            if (SecurityPaths.isOptionalAuth(request)) {
                // 可选认证：账号不可用等价于"未登录"，交给 Controller 输出统一的 40101
                SecurityContextHolder.clearContext();
                log.debug("可选认证路径放行（账号不可用）：{} {}", request.getMethod(), request.getRequestURI());
                filterChain.doFilter(request, response);
                return;
            }
            reject(request, response, filterChain, ErrorCode.ACCOUNT_DISABLED, "account-inactive");
            return;
        }

        authenticate(request, verification, token);
        filterChain.doFilter(request, response);
    }

    /**
     * 失败处理：公开/可选路径匿名放行，受保护路径写 401 并终止链路。
     *
     * <p>"匿名放行"不是"忽略错误"，而是有意把失败的 token 降级为匿名身份，
     * 这正是 Q2 要求的语义：公开页面不能因为用户 token 过期就整页不可用。
     */
    private void reject(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain,
                        ErrorCode errorCode, String reason) throws ServletException, IOException {
        SecurityContextHolder.clearContext();

        if (SecurityPaths.isPublic(request) || SecurityPaths.isOptionalAuth(request)) {
            log.debug("匿名放行 {} {} reason={}", request.getMethod(), request.getRequestURI(), reason);
            filterChain.doFilter(request, response);
            return;
        }

        log.info("拒绝访问 {} {} -> {}/{} reason={}", request.getMethod(), request.getRequestURI(),
                errorCode.httpStatus(), errorCode.code(), reason);
        authenticationEntryPoint.write(request, response, errorCode);
    }

    /**
     * 吊销状态无法判定时的失败出口（fail-closed，W6-0.2）。
     *
     * <p>与 {@link #reject} 的关键差别：<b>没有匿名放行分支</b>。
     * 可选认证路径（{@code GET /auth/session}）在 token 失效时按"未登录"处理是合理的；
     * 但"数据库不可用"不是 token 的问题，若也降级成匿名，客户端会看到 40101 并认为"登录过期"，
     * 既误导排障，也把服务故障伪装成凭证失效。因此这里一律写 500/50000。
     */
    private void failClosed(HttpServletRequest request, HttpServletResponse response) throws IOException {
        SecurityContextHolder.clearContext();
        log.error("吊销状态不可用，拒绝请求（fail-closed）{} {}", request.getMethod(), request.getRequestURI());
        authenticationEntryPoint.write(request, response, ErrorCode.INTERNAL_ERROR);
    }

    /** 建立认证上下文：JwtAuthenticationToken + ROLE_* 权限，供 AuthorizationFilter 与 CurrentUser 使用。 */
    private void authenticate(HttpServletRequest request, JwtVerifier.Verification verification, String rawToken) {
        JWTClaimsSet claims = verification.claims();

        Jwt.Builder builder = Jwt.withTokenValue(rawToken).header("alg", "HS256");
        // Security 7 的 Jwt.Builder 只接受 Instant 型时间 claim，而 Nimbus 的 claims 是 java.util.Date，
        // 直接 putAll 会抛 "timestamps must be of type Instant"，必须逐个转换。
        claims.getClaims().forEach((name, value) -> builder.claim(name, toInstantClaim(value)));
        Jwt jwt = builder.build();

        JwtAuthenticationToken authentication =
                new JwtAuthenticationToken(jwt, toAuthorities(claims.getClaim("rol")), String.valueOf(verification.userId()));
        authentication.setDetails(new WebAuthenticationDetailsSource().buildDetails(request));

        SecurityContext context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(authentication);
        SecurityContextHolder.setContext(context);
    }

    private static Object toInstantClaim(Object value) {
        if (value instanceof Date date) {
            return date.toInstant();
        }
        if (value instanceof List<?> list) {
            return list.stream().map(JwtAuthenticationFilter::toInstantClaim).toList();
        }
        return value;
    }

    /** {@code rol} claim → Spring Security 的 {@code ROLE_*} 权限（hasRole("ADMIN") 依赖此前缀）。 */
    private static List<GrantedAuthority> toAuthorities(Object rolesClaim) {
        List<GrantedAuthority> authorities = new ArrayList<>();
        if (rolesClaim instanceof List<?> roles) {
            for (Object role : roles) {
                if (role != null && !role.toString().isBlank()) {
                    authorities.add(new SimpleGrantedAuthority("ROLE_" + role.toString().toUpperCase(Locale.ROOT)));
                }
            }
        }
        return authorities;
    }
}
