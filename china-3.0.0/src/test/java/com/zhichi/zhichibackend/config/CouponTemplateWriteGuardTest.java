package com.zhichi.zhichibackend.config;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.web.util.matcher.RequestMatcher;
import org.springframework.web.util.pattern.PathPattern;
import org.springframework.web.util.pattern.PathPatternParser;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 券模板写接口的门禁守卫（W6-3）。
 *
 * <p><b>防的是什么</b>：模板写路由不在 {@code /api/v1/admin/**} 下（前端契约如此），
 * 因此它们的 ADMIN 角色门与 step-up 覆盖<b>全靠显式登记</b>：
 * 漏登记一次，任何登录用户都能发券/删券，而接口照常 200，没有任何报错。
 * 这类"静默失效"只能靠断言注册表本身来防。
 *
 * <p><b>三条断言</b>：
 * <ol>
 *   <li>四条写路由（POST / PATCH / POST toggle / DELETE）都落在 {@code SecurityPaths.ADMIN_AREA}；</li>
 *   <li>同一路径的 <b>GET 不得</b>落在 ADMIN 分区——C 端要能浏览可用券；</li>
 *   <li>四条写路由都被"仅写方法"的 step-up 模式覆盖，且 GET 虽然路径命中但
 *       {@link MutatingOnlyStepUpInterceptor#requiresStepUp(String)} 为 false。</li>
 * </ol>
 */
class CouponTemplateWriteGuardTest {

    private static final PathPatternParser PARSER = new PathPatternParser();

    private static MockHttpServletRequest request(String method, String path) {
        String uri = "/api/v1" + path;
        MockHttpServletRequest req = new MockHttpServletRequest(method, uri);
        req.setRequestURI(uri);
        req.setServletPath(uri);
        return req;
    }

    @Test
    @DisplayName("四条模板写路由必须落在 ADMIN 分区（前端契约把路径放在 /coupons 下，必须显式登记）")
    void writeRoutesRequireAdminRole() {
        String[][] writes = {
                {"POST", "/coupons/templates"},
                {"PATCH", "/coupons/templates/1"},
                {"POST", "/coupons/templates/1/toggle"},
                {"DELETE", "/coupons/templates/1"}
        };
        for (String[] route : writes) {
            assertThat(matchesAdmin(route[0], route[1]))
                    .as("%s %s 必须要求 ADMIN（否则任何登录用户都能发券）", route[0], route[1])
                    .isTrue();
            assertThat(SecurityPaths.isProtected(request(route[0], route[1])))
                    .as("%s %s 必须是受保护路由", route[0], route[1])
                    .isTrue();
        }
    }

    @Test
    @DisplayName("同一路径的 GET 不得进 ADMIN 分区（C 端浏览可用券的入口）")
    void readRoutesStayAvailableToLoggedInUsers() {
        assertThat(matchesAdmin("GET", "/coupons/templates")).isFalse();
        assertThat(matchesAdmin("GET", "/coupons/templates/1")).isFalse();
        // 但仍要求登录（anyRequest().authenticated()），不是公开路由
        assertThat(SecurityPaths.isPublic(request("GET", "/coupons/templates"))).isFalse();
        assertThat(SecurityPaths.isProtected(request("GET", "/coupons/templates"))).isTrue();
    }

    @Test
    @DisplayName("step-up：写方法命中仅写模式，GET 命中路径但不要求 step-up")
    void stepUpOnlyForMutatingMethods() {
        assertThat(isWritePatternCovered("/api/v1/coupons/templates")).isTrue();
        assertThat(isWritePatternCovered("/api/v1/coupons/templates/1")).isTrue();
        assertThat(isWritePatternCovered("/api/v1/coupons/templates/1/toggle")).isTrue();

        assertThat(MutatingOnlyStepUpInterceptor.requiresStepUp("POST")).isTrue();
        assertThat(MutatingOnlyStepUpInterceptor.requiresStepUp("patch")).isTrue();
        assertThat(MutatingOnlyStepUpInterceptor.requiresStepUp("PUT")).isTrue();
        assertThat(MutatingOnlyStepUpInterceptor.requiresStepUp("DELETE")).isTrue();
        assertThat(MutatingOnlyStepUpInterceptor.requiresStepUp("GET")).isFalse();
        assertThat(MutatingOnlyStepUpInterceptor.requiresStepUp("HEAD")).isFalse();
        assertThat(MutatingOnlyStepUpInterceptor.requiresStepUp("OPTIONS")).isFalse();
        assertThat(MutatingOnlyStepUpInterceptor.requiresStepUp(null)).isFalse();
    }

    @Test
    @DisplayName("仅写模式不得误伤其它业务路径（防模式放宽）")
    void writePatternsAreNarrow() {
        assertThat(isWritePatternCovered("/api/v1/coupons/mine/1/consume")).isFalse();
        assertThat(isWritePatternCovered("/api/v1/coupons/1/claim")).isFalse();
        assertThat(isWritePatternCovered("/api/v1/shops/S1/coupon-scopes/1")).isFalse();
        assertThat(isWritePatternCovered("/api/v1/orders")).isFalse();
    }

    private static boolean matchesAdmin(String method, String path) {
        for (RequestMatcher matcher : SecurityPaths.adminMatchers()) {
            if (matcher.matches(request(method, path))) {
                return true;
            }
        }
        return false;
    }

    private static boolean isWritePatternCovered(String fullPath) {
        for (String pattern : WebConfig.STEP_UP_WRITE_ONLY_PATTERNS) {
            PathPattern compiled = PARSER.parse(pattern);
            if (compiled.matches(org.springframework.http.server.PathContainer.parsePath(fullPath))) {
                return true;
            }
        }
        return false;
    }
}
