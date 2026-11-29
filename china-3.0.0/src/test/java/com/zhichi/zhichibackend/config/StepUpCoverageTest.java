package com.zhichi.zhichibackend.config;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.mvc.method.RequestMappingInfo;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;
import org.springframework.web.util.pattern.PathPattern;
import org.springframework.web.util.pattern.PathPatternParser;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Step-up 覆盖守卫（W5 Stage 1.1 / C 项）。
 *
 * <p><b>为什么需要这一层</b>：`{@code AdminStepUpInterceptor}` 是按<b>路径前缀</b>注册的，
 * 它不写在 Controller 上，也没有注解可查。因此"新增一个 artisan 类接口但忘了登记"
 * 不会编译失败、不会报错、接口照常 200 —— step-up 静默消失。
 * 这类缺陷无法靠"给现有两个接口写用例"防住（用例只覆盖已知路径）。
 *
 * <p>本测试改为<b>拿运行时真实的路由表</b>（{@code RequestMappingHandlerMapping}）
 * 反向校验：凡是落在 {@code /api/v1/admin/} 或 {@code /api/v1/auth/artisan/} 下的路由，
 * 必须被 {@link WebConfig#STEP_UP_PATH_PATTERNS} 里某条模式匹配到。新增路由不登记 → 直接红。
 *
 * <p>另外两条反向断言同样重要：
 * <ul>
 *   <li>{@code /auth/admin-verify/**} 必须<b>不被</b>覆盖——否则 step-up 入口自己要求 step-up，死锁；</li>
 *   <li>普通业务/会话路径必须<b>不被</b>覆盖——防止有人把模式放宽成 {@code /api/v1/**}。</li>
 * </ul>
 *
 * <p>不连库、不写库：只读 Spring 已构建好的路由表。
 */
@SpringBootTest
class StepUpCoverageTest {

    private static final String ARTISAN_PREFIX = "/api/v1/auth/artisan/";
    private static final String ADMIN_PREFIX = "/api/v1/admin/";

    private static final PathPatternParser PARSER = new PathPatternParser();

    @Autowired
    @org.springframework.beans.factory.annotation.Qualifier("requestMappingHandlerMapping")
    private RequestMappingHandlerMapping handlerMapping;

    @Test
    @DisplayName("① 两个 artisan 接口都存在，且都被 step-up 模式覆盖")
    void artisanRoutesAreCovered() {
        Set<String> routes = routePatterns();

        assertTrue(routes.contains("/api/v1/auth/artisan/grant"),
                "路由表里找不到 grant，测试基线失效（路径被改名？）：" + artisanRoutes(routes));
        assertTrue(routes.contains("/api/v1/auth/artisan/revoke"),
                "路由表里找不到 revoke，测试基线失效（路径被改名？）：" + artisanRoutes(routes));

        for (String route : artisanRoutes(routes)) {
            assertTrue(isStepUpCovered(route),
                    "artisan 路由未被 step-up 覆盖（请在 WebConfig.STEP_UP_PATH_PATTERNS 登记）：" + route);
        }
    }

    @Test
    @DisplayName("② 所有 /admin/ 路由均被 step-up 模式覆盖")
    void adminRoutesAreCovered() {
        List<String> adminRoutes = routePatterns().stream()
                .filter(r -> r.startsWith(ADMIN_PREFIX))
                .toList();

        assertFalse(adminRoutes.isEmpty(), "路由表里没有任何 /admin/ 路由，测试基线失效");
        for (String route : adminRoutes) {
            assertTrue(isStepUpCovered(route), "后台路由未被 step-up 覆盖：" + route);
        }
    }

    @Test
    @DisplayName("③ step-up 入口自身不得被覆盖（否则死锁）")
    void stepUpEntrypointsMustNotBeCovered() {
        List<String> entrypoints = List.of(
                "/api/v1/auth/admin-verify/sms-code",
                "/api/v1/auth/admin-verify");

        for (String path : entrypoints) {
            assertFalse(isStepUpCovered(path),
                    "step-up 入口被拦截器覆盖会导致死锁（验证前就要求已验证）：" + path);
        }
    }

    @Test
    @DisplayName("④ 普通会话/公开路径不得被覆盖（防模式放宽）")
    void normalRoutesMustNotBeCovered() {
        List<String> normal = List.of(
                "/api/v1/auth/session",
                "/api/v1/auth/sms-code",
                "/api/v1/auth/login/phone",
                "/api/v1/products");

        for (String path : normal) {
            assertFalse(isStepUpCovered(path), "非特权路径不应要求 step-up：" + path);
        }
    }

    // ------------------------------------------------------------------ 内部

    private Set<String> routePatterns() {
        Set<String> patterns = new LinkedHashSet<>();
        for (Map.Entry<RequestMappingInfo, HandlerMethod> entry : handlerMapping.getHandlerMethods().entrySet()) {
            RequestMappingInfo info = entry.getKey();
            if (info.getPathPatternsCondition() != null) {
                patterns.addAll(info.getPathPatternsCondition().getPatternValues());
            }
        }
        return patterns;
    }

    private static List<String> artisanRoutes(Set<String> routes) {
        return routes.stream().filter(r -> r.startsWith(ARTISAN_PREFIX)).toList();
    }

    private static boolean isStepUpCovered(String path) {
        for (String pattern : WebConfig.STEP_UP_PATH_PATTERNS) {
            PathPattern compiled = PARSER.parse(pattern);
            if (compiled.matches(org.springframework.http.server.PathContainer.parsePath(path))) {
                return true;
            }
        }
        return false;
    }
}
