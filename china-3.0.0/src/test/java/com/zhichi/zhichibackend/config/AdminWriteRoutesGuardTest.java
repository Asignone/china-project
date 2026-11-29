package com.zhichi.zhichibackend.config;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.server.PathContainer;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.mvc.method.RequestMappingInfo;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;
import org.springframework.web.util.pattern.PathPattern;
import org.springframework.web.util.pattern.PathPatternParser;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * W6-1 管理端写操作接线 · 权限/Step-up 覆盖守卫。
 *
 * <p><b>守什么</b>：21 条 PC 管理端写接口本身在 W6-1 之前就已实装，本轮只做前端接线。
 * 因此最大的风险不是"接口不通"，而是<b>新增或改名一条写路由后，它悄悄脱离了
 * {@code /api/v1/admin/**} 前缀</b>——一旦脱离，{@code SecurityConfig} 的 ADMIN 角色门与
 * {@code AdminStepUpInterceptor} 的二次验证都不再生效，而页面依然返回 200。
 *
 * <p>与 {@link StepUpCoverageTest} 的分工：
 * <ul>
 *   <li>StepUpCoverageTest 从路由表**反向**扫「所有 admin 路由是否被覆盖」，防漏登记；</li>
 *   <li>本测试从 W6-1 冻结清单**正向**点名 21 条写路由，防"路径被改名/方法被换"
 *       导致验收脚本与前端 API 层打到一个不存在或不安全的地址；</li>
 *   <li>同时反向确认 2 条用户侧接线**不**在 step-up 覆盖范围——它们只要求登录态，
 *       误挂到 /admin/** 会让普通用户无法删除自己的素材或撤回申请。</li>
 * </ul>
 *
 * <p>不连库、不写库：只读 Spring 已构建好的路由表与 {@link WebConfig} 的常量。
 */
@SpringBootTest
class AdminWriteRoutesGuardTest {

    private static final PathPatternParser PARSER = new PathPatternParser();
    private static final String ADMIN_PREFIX = "/api/v1/admin/";

    private record Route(String path, RequestMethod method) {
    }

    /** 与 docs/01-接口契约.md 及 PC 端 adminWriteContracts.spec.ts 同一份清单。 */
    private static final List<Route> W6_1_ADMIN_WRITES = List.of(
            new Route("/api/v1/admin/accounts/{id}/status", RequestMethod.POST),
            new Route("/api/v1/admin/products/{id}/audit", RequestMethod.POST),
            new Route("/api/v1/admin/shops/applications/{no}/decide", RequestMethod.POST),
            new Route("/api/v1/admin/shops/{shopId}/status", RequestMethod.POST),
            new Route("/api/v1/admin/shops/{shopId}/qualifications/{docId}/review", RequestMethod.POST),
            new Route("/api/v1/admin/announcements", RequestMethod.POST),
            new Route("/api/v1/admin/announcements/{id}", RequestMethod.PATCH),
            new Route("/api/v1/admin/announcements/{id}", RequestMethod.DELETE),
            new Route("/api/v1/admin/announcements/{id}/publish", RequestMethod.POST),
            new Route("/api/v1/admin/announcements/{id}/withdraw", RequestMethod.POST),
            new Route("/api/v1/admin/announcements/{id}/restore", RequestMethod.POST),
            new Route("/api/v1/admin/activities", RequestMethod.POST),
            new Route("/api/v1/admin/activities/{id}", RequestMethod.PATCH),
            new Route("/api/v1/admin/activities/{id}", RequestMethod.DELETE),
            new Route("/api/v1/admin/activities/{id}/status", RequestMethod.POST),
            new Route("/api/v1/admin/activities/{id}/applications", RequestMethod.POST),
            new Route("/api/v1/admin/activities/{id}/applications/{appId}/review", RequestMethod.POST),
            new Route("/api/v1/admin/activities/{id}/applications/batch-review", RequestMethod.POST),
            new Route("/api/v1/admin/activities/{id}/result", RequestMethod.POST),
            new Route("/api/v1/admin/settings", RequestMethod.PATCH),
            new Route("/api/v1/admin/settings/reset", RequestMethod.POST)
    );

    /** 用户侧 2 条：只要求登录态 + 本人归属，绝不能被 step-up 拦。 */
    private static final List<Route> W6_1_USER_WRITES = List.of(
            new Route("/api/v1/shops/applications/{no}/withdraw", RequestMethod.POST),
            new Route("/api/v1/media/**", RequestMethod.DELETE)
    );

    @Autowired
    @Qualifier("requestMappingHandlerMapping")
    private RequestMappingHandlerMapping handlerMapping;

    @Test
    @DisplayName("① W6-1 的 21 条管理端写路由全部真实存在，且 HTTP 方法正确")
    void allAdminWriteRoutesExist() {
        assertEquals(21, W6_1_ADMIN_WRITES.size(), "冻结清单本身被改动，须同步 CSV 与前端契约测试");

        Map<String, Set<RequestMethod>> table = routeTable();
        for (Route route : W6_1_ADMIN_WRITES) {
            Set<RequestMethod> methods = table.get(route.path());
            assertTrue(methods != null, "路由表里找不到：" + route.path());
            assertTrue(methods.contains(route.method()),
                    route.path() + " 缺少 " + route.method() + "（实际 " + methods + "）");
        }
    }

    @Test
    @DisplayName("② 21 条管理端写路由都在 /admin/** 下，且被 step-up 模式覆盖")
    void allAdminWritesAreRoleAndStepUpProtected() {
        for (Route route : W6_1_ADMIN_WRITES) {
            assertTrue(route.path().startsWith(ADMIN_PREFIX),
                    "管理端写操作脱离 /admin/**，ADMIN 角色门会失效：" + route.path());
            assertTrue(isStepUpCovered(route.path()),
                    "管理端写操作未被 step-up 覆盖：" + route.path());
        }
    }

    @Test
    @DisplayName("③ 2 条用户侧接线存在，但不得被 step-up 覆盖")
    void userSideWritesAreAuthenticatedOnly() {
        Map<String, Set<RequestMethod>> table = routeTable();
        for (Route route : W6_1_USER_WRITES) {
            Set<RequestMethod> methods = table.get(route.path());
            assertTrue(methods != null && methods.contains(route.method()),
                    "用户侧写路由不存在或方法不符：" + route.path());
            assertFalse(isStepUpCovered(route.path()),
                    "用户侧写操作被 step-up 拦住会让普通用户无法使用：" + route.path());
        }
    }

    // ------------------------------------------------------------------ 内部

    private Map<String, Set<RequestMethod>> routeTable() {
        Map<String, Set<RequestMethod>> table = new HashMap<>();
        for (Map.Entry<RequestMappingInfo, HandlerMethod> entry : handlerMapping.getHandlerMethods().entrySet()) {
            RequestMappingInfo info = entry.getKey();
            if (info.getPathPatternsCondition() == null) {
                continue;
            }
            Set<RequestMethod> methods = info.getMethodsCondition().getMethods();
            for (String pattern : info.getPathPatternsCondition().getPatternValues()) {
                table.computeIfAbsent(pattern, k -> new HashSet<>()).addAll(methods);
            }
        }
        return table;
    }

    private static boolean isStepUpCovered(String path) {
        PathContainer container = PathContainer.parsePath(path);
        for (String pattern : WebConfig.STEP_UP_PATH_PATTERNS) {
            if (PARSER.parse(pattern).matches(container)) {
                return true;
            }
        }
        return false;
    }
}
