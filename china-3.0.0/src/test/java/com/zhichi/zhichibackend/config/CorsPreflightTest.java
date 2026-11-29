package com.zhichi.zhichibackend.config;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;

/**
 * 跨域预检行为（W5 Stage 0 / S0-3）。
 *
 * <p>要验证的不是"配置读到了"，而是浏览器实际会看到什么：
 * <ol>
 *   <li>白名单来源的预检请求被放行，并回写 {@code Access-Control-Allow-Origin}；</li>
 *   <li>非白名单来源<b>拿不到</b>该响应头（浏览器因此拒绝跨域读响应）；</li>
 *   <li>不回写 {@code Access-Control-Allow-Credentials}——认证走 Bearer，
 *       开启凭据只会扩大 CSRF 面。</li>
 * </ol>
 *
 * <p>用 {@code @SpringBootTest} 而非纯单测：CORS 由 Security 过滤器链承担，
 * 只测配置对象会漏掉"链上到底有没有生效"这一类问题。
 *
 * <p>注意：这里断言的是<b>开发默认白名单</b>（{@code localhost:5173}）。生产环境的
 * "非空 + 禁通配符"由 {@code StartupGuardProdConfigTest} 覆盖，两者互补。
 */
@SpringBootTest
class CorsPreflightTest {

    private static final String ALLOWED_ORIGIN = "http://localhost:5173";
    private static final String DENIED_ORIGIN = "https://evil.example.com";

    @Autowired
    private WebApplicationContext context;

    private MockMvc mockMvc;

    private MockMvc mvc() {
        if (mockMvc == null) {
            mockMvc = MockMvcBuilders.webAppContextSetup(context).build();
        }
        return mockMvc;
    }

    @Test
    @DisplayName("① 白名单来源的预检 → 回写允许头，且不带凭据")
    void allowedOriginPassesPreflight() throws Exception {
        MvcResult result = mvc().perform(options("/api/v1/auth/session")
                        .header(HttpHeaders.ORIGIN, ALLOWED_ORIGIN)
                        .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "GET"))
                .andReturn();

        String allowOrigin = result.getResponse().getHeader(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN);
        assertEquals(ALLOWED_ORIGIN, allowOrigin, "白名单来源必须被回写");
        assertNull(result.getResponse().getHeader(HttpHeaders.ACCESS_CONTROL_ALLOW_CREDENTIALS),
                "不得开启凭据型跨域（Bearer 认证不需要 Cookie）");
    }

    @Test
    @DisplayName("② 非白名单来源的预检 → 不回写允许头")
    void deniedOriginGetsNoAllowHeader() throws Exception {
        MvcResult result = mvc().perform(options("/api/v1/auth/session")
                        .header(HttpHeaders.ORIGIN, DENIED_ORIGIN)
                        .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "GET"))
                .andReturn();

        assertNull(result.getResponse().getHeader(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN),
                "非白名单来源不得拿到 CORS 允许头");
    }

    @Test
    @DisplayName("③ 实际请求：白名单来源回写允许头，非白名单不回写")
    void actualRequestHonoursAllowList() throws Exception {
        MvcResult allowed = mvc().perform(get("/api/v1/auth/session")
                        .header(HttpHeaders.ORIGIN, ALLOWED_ORIGIN))
                .andReturn();
        assertEquals(ALLOWED_ORIGIN,
                allowed.getResponse().getHeader(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN));

        MvcResult denied = mvc().perform(get("/api/v1/auth/session")
                        .header(HttpHeaders.ORIGIN, DENIED_ORIGIN))
                .andReturn();
        assertNull(denied.getResponse().getHeader(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN));
    }
}
