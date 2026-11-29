package com.zhichi.zhichibackend.common.auth;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.zhichi.zhichibackend.config.AuthProperties;
import com.zhichi.zhichibackend.config.RestAuthenticationEntryPoint;
import com.zhichi.zhichibackend.config.StartupGuard;
import com.zhichi.zhichibackend.config.TestGuards;
import com.zhichi.zhichibackend.module.auth.mapper.UserAccountStatusMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.context.SecurityContextHolder;

import javax.crypto.spec.SecretKeySpec;
import java.time.Instant;
import java.util.Base64;
import java.util.Date;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@link JwtAuthenticationFilter} 的吊销链路单测（W6-0.2 / 方案 C1）。
 *
 * <p>这里测的不是"过滤器能跑"，而是四件容易做错、做错就很危险的事：
 * <ol>
 *   <li><b>顺序</b>：验签与 exp 必须排在吊销查询<b>之前</b>——否则伪造 jti 就能触发数据库查询
 *       （未认证方放大器），过期 token 也会白查一次；</li>
 *   <li><b>PUBLIC 不查库</b>：公开页不能因为鉴权依赖故障而不可用；</li>
 *   <li><b>fail-closed</b>：查询失败必须拒绝，且<b>不能</b>降级成匿名（否则客户端看到 40101
 *       会误判"登录过期"）；</li>
 *   <li><b>单 token 粒度</b>：吊销一个 jti 不影响同账号另一个 token。</li>
 * </ol>
 *
 * <p>不加载 Spring、不连库：JwtVerifier 用真实实现（真验签），Mapper 用替身。
 */
class JwtAuthenticationFilterRevocationTest {

    private static final long USER_ID = 119L;
    private static final String JTI_A = "11111111-1111-1111-1111-111111111111";
    private static final String JTI_B = "22222222-2222-2222-2222-222222222222";

    private AuthProperties authProperties;
    private StartupGuard guard;
    private JwtIssuer issuer;
    private JwtVerifier verifier;
    private StubChecker checker;
    private StubAccountStatusStore accountStore;
    private JwtAuthenticationFilter filter;

    @BeforeEach
    void setUp() {
        authProperties = TestGuards.auth();
        guard = TestGuards.guard(authProperties);
        issuer = new JwtIssuer(guard, authProperties);
        verifier = new JwtVerifier(guard);
        checker = new StubChecker();
        accountStore = new StubAccountStatusStore(true);
        filter = new JwtAuthenticationFilter(
                verifier, checker, accountStore,
                new RestAuthenticationEntryPoint(new tools.jackson.databind.ObjectMapper()));
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    @Test
    @DisplayName("① 已吊销 token 访问受保护接口 → 401/40102，且不再查账号状态")
    void revokedTokenIsRejectedOnProtected() throws Exception {
        checker.result = RevokedTokenChecker.Result.REVOKED;
        MockHttpServletRequest request = request("GET", "/api/v1/orders", validToken(JTI_A));
        MockHttpServletResponse response = new MockHttpServletResponse();
        MockFilterChain chain = new MockFilterChain();

        filter.doFilter(request, response, chain);

        assertEquals(401, response.getStatus());
        assertTrue(response.getContentAsString().contains("40102"),
                "应为 40102，实际响应：" + response.getContentAsString());
        assertNull(chain.getRequest(), "被拒绝的请求不应继续走过滤器链");
        assertEquals(1, checker.calls, "应恰好查询一次吊销表");
        assertEquals(0, accountStore.calls, "吊销判定必须排在账号状态之前");
    }

    @Test
    @DisplayName("② 同账号另一个 token 不受影响（单 token 粒度）")
    void otherTokenOfSameUserStillWorks() throws Exception {
        checker.result = RevokedTokenChecker.Result.NOT_REVOKED;
        MockHttpServletRequest request = request("GET", "/api/v1/orders", validToken(JTI_B));
        MockHttpServletResponse response = new MockHttpServletResponse();
        MockFilterChain chain = new MockFilterChain();

        filter.doFilter(request, response, chain);

        assertEquals(200, response.getStatus());
        assertNotNull(chain.getRequest(), "未吊销的 token 应继续走链路");
        assertNotNull(SecurityContextHolder.getContext().getAuthentication(),
                "应建立认证上下文");
    }

    @Test
    @DisplayName("③ PUBLIC 路径不查吊销表（即使 token 已吊销也按匿名/正常放行）")
    void publicPathSkipsRevocationLookup() throws Exception {
        checker.result = RevokedTokenChecker.Result.REVOKED;
        MockHttpServletRequest request = request("GET", "/api/v1/products", validToken(JTI_A));
        MockHttpServletResponse response = new MockHttpServletResponse();
        MockFilterChain chain = new MockFilterChain();

        filter.doFilter(request, response, chain);

        assertNotNull(chain.getRequest(), "公开路径必须放行");
        assertEquals(0, checker.calls, "PUBLIC 路径不得产生吊销查询");
    }

    @Test
    @DisplayName("④ 已过期 token → 401/40103，且不进吊销查询")
    void expiredTokenDoesNotHitRevocationTable() throws Exception {
        String expired = craftToken(TestGuards.JWT_SECRET_B64, Instant.now().minusSeconds(60), JTI_A);
        MockHttpServletRequest request = request("GET", "/api/v1/orders", expired);
        MockHttpServletResponse response = new MockHttpServletResponse();
        MockFilterChain chain = new MockFilterChain();

        filter.doFilter(request, response, chain);

        assertEquals(401, response.getStatus());
        assertTrue(response.getContentAsString().contains("40103"));
        assertEquals(0, checker.calls, "过期 token 不应触发吊销查询（exp 判定在前）");
    }

    @Test
    @DisplayName("⑤ 签名错误 token → 401/40102，且不进吊销查询")
    void badSignatureDoesNotHitRevocationTable() throws Exception {
        // 用另一套密钥签发：结构合法、签名不通过
        byte[] otherKey = new byte[48];
        for (int i = 0; i < otherKey.length; i++) {
            otherKey[i] = (byte) ('A' + (i % 26));
        }
        String forged = craftToken(Base64.getEncoder().encodeToString(otherKey),
                Instant.now().plusSeconds(3600), JTI_A);
        MockHttpServletRequest request = request("GET", "/api/v1/orders", forged);
        MockHttpServletResponse response = new MockHttpServletResponse();
        MockFilterChain chain = new MockFilterChain();

        filter.doFilter(request, response, chain);

        assertEquals(401, response.getStatus());
        assertTrue(response.getContentAsString().contains("40102"));
        assertEquals(0, checker.calls, "验签失败不得触发数据库查询（防未认证放大器）");
    }

    @Test
    @DisplayName("⑥ 吊销查询异常 + 受保护接口 → 500/50000（fail-closed，不放行）")
    void unavailableFailsClosedOnProtected() throws Exception {
        checker.result = RevokedTokenChecker.Result.UNAVAILABLE;
        MockHttpServletRequest request = request("GET", "/api/v1/orders", validToken(JTI_A));
        MockHttpServletResponse response = new MockHttpServletResponse();
        MockFilterChain chain = new MockFilterChain();

        filter.doFilter(request, response, chain);

        assertEquals(500, response.getStatus());
        assertTrue(response.getContentAsString().contains("50000"),
                "服务故障不得伪装成 40102，实际响应：" + response.getContentAsString());
        assertNull(chain.getRequest(), "fail-closed 时不得继续走链路");
    }

    @Test
    @DisplayName("⑦ 吊销查询异常 + 可选认证路径 → 500（不降级成匿名）")
    void unavailableDoesNotDegradeToAnonymousOnOptionalAuth() throws Exception {
        checker.result = RevokedTokenChecker.Result.UNAVAILABLE;
        MockHttpServletRequest request = request("GET", "/api/v1/auth/session", validToken(JTI_A));
        MockHttpServletResponse response = new MockHttpServletResponse();
        MockFilterChain chain = new MockFilterChain();

        filter.doFilter(request, response, chain);

        assertEquals(500, response.getStatus(),
                "可选认证路径也不能把'依赖不可用'伪装成'未登录'");
        assertNull(chain.getRequest());
    }

    @Test
    @DisplayName("⑧ 未吊销但账号已禁用 → 401/40105")
    void inactiveAccountStillRejected() throws Exception {
        checker.result = RevokedTokenChecker.Result.NOT_REVOKED;
        accountStore = new StubAccountStatusStore(false);
        filter = new JwtAuthenticationFilter(
                verifier, checker, accountStore,
                new RestAuthenticationEntryPoint(new tools.jackson.databind.ObjectMapper()));
        MockHttpServletRequest request = request("GET", "/api/v1/orders", validToken(JTI_A));
        MockHttpServletResponse response = new MockHttpServletResponse();
        MockFilterChain chain = new MockFilterChain();

        filter.doFilter(request, response, chain);

        assertEquals(401, response.getStatus());
        assertTrue(response.getContentAsString().contains("40105"));
        assertEquals(1, accountStore.calls);
    }

    /* ---------------- 夹具 ---------------- */

    private String validToken(String jti) {
        // JwtIssuer 内部随机 jti，这里需要固定值 → 用同一密钥手工签发，保证 jti 可控
        return craftToken(TestGuards.JWT_SECRET_B64, Instant.now().plusSeconds(3600), jti);
    }

    private static String craftToken(String secretB64, Instant expiresAt, String jti) {
        try {
            SecretKeySpec key = new SecretKeySpec(Base64.getDecoder().decode(secretB64), "HmacSHA256");
            JWTClaimsSet claims = new JWTClaimsSet.Builder()
                    .subject(String.valueOf(USER_ID))
                    .claim("uno", "T100003")
                    .claim("rol", List.of("admin", "customer"))
                    .claim("tst", true)
                    .issueTime(Date.from(Instant.now().minusSeconds(60)))
                    .expirationTime(Date.from(expiresAt))
                    .jwtID(jti)
                    .build();
            SignedJWT jwt = new SignedJWT(new JWSHeader(JWSAlgorithm.HS256), claims);
            jwt.sign(new MACSigner(key));
            return jwt.serialize();
        } catch (Exception e) {
            throw new IllegalStateException("测试 token 构造失败", e);
        }
    }

    private static MockHttpServletRequest request(String method, String uri, String token) {
        MockHttpServletRequest request = new MockHttpServletRequest(method, uri);
        request.addHeader("Authorization", "Bearer " + token);
        return request;
    }

    /** 替身：可控三态 + 调用计数。 */
    private static class StubChecker extends RevokedTokenChecker {

        private RevokedTokenChecker.Result result = RevokedTokenChecker.Result.NOT_REVOKED;
        private int calls;

        StubChecker() {
            super(null);
        }

        @Override
        public Result check(String jti) {
            calls++;
            return result;
        }
    }

    /** 替身：账号状态可控 + 调用计数（用于断言顺序）。 */
    private static class StubAccountStatusStore extends AccountStatusStore {

        private final boolean active;
        private int calls;

        StubAccountStatusStore(boolean active) {
            super(new UserAccountStatusMapper() {
                @Override
                public AccountStatusRow selectStatus(long userId) {
                    return null;
                }
            }, new AuthProperties());
            this.active = active;
        }

        @Override
        public boolean isActive(long userId) {
            calls++;
            return active;
        }
    }
}
