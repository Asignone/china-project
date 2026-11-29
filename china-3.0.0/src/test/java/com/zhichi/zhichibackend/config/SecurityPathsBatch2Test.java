package com.zhichi.zhichibackend.config;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.web.util.matcher.RequestMatcher;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Batch 2（T0-9）接线单测：只验"5 条路径落在哪个分区"，不碰实现层。
 *
 * <p>意义：这 5 条接口的实现仍是 501 占位，行为上只能观测到"被放行 / 被拒"。
 * 用 matcher 单测把接线结论固化下来，比只靠 HTTP 用例更早暴露"改错分区"或"多加一条"。
 */
class SecurityPathsBatch2Test {

    private static MockHttpServletRequest request(HttpMethod method, String uri) {
        MockHttpServletRequest req = new MockHttpServletRequest(method.name(), uri);
        req.setRequestURI(uri);
        req.setServletPath(uri);
        return req;
    }

    private static boolean matchesAny(RequestMatcher[] matchers, HttpMethod method, String uri) {
        MockHttpServletRequest req = request(method, uri);
        for (RequestMatcher matcher : matchers) {
            if (matcher.matches(req)) {
                return true;
            }
        }
        return false;
    }

    @Test
    @DisplayName("计数：PUBLIC 19 条 / ARTISAN 10 条 / AUTHENTICATED 7 条（P0-1 券范围读下放）")
    void matcherCounts() {
        // 变化登记：PUBLIC 18→19（P1 +GET /media/**）；
        // ARTISAN 5→8（P1 +PATCH 店铺资料/店铺装修/作品装修）→12（P2 +4 条商品写）→10（P0-1 券范围读 2 条下放）
        // AUTHENTICATED 5→7（P0-1 +券范围读 2 条）
        assertThat(SecurityPaths.publicMatchers()).hasSize(19);
        assertThat(SecurityPaths.artisanMatchers()).hasSize(10);
        assertThat(SecurityPaths.authenticatedMatchers()).hasSize(7);
    }

    @Test
    @DisplayName("B2-01/02：GET /shops/{sid}/profile 属 PUBLIC，不再受保护")
    void shopProfileIsPublic() {
        String uri = "/api/v1/shops/S-DEV-01/profile";
        assertThat(SecurityPaths.isPublic(request(HttpMethod.GET, uri))).isTrue();
        assertThat(SecurityPaths.isOptionalAuth(request(HttpMethod.GET, uri))).isFalse();
        assertThat(SecurityPaths.isProtected(request(HttpMethod.GET, uri))).isFalse();
        // 不能因为加了 profile 就把整个 /shops/{sid}/** 放成公开
        assertThat(SecurityPaths.isPublic(request(HttpMethod.GET, "/api/v1/shops/S-DEV-01/coupon-scopes"))).isFalse();
        assertThat(SecurityPaths.isPublic(request(HttpMethod.GET, "/api/v1/shops/S-DEV-01/messages"))).isFalse();
    }

    @Test
    @DisplayName("B2-03~09 + P1：匠人域路由命中 ARTISAN/ADMIN matcher")
    void artisanRoutesAreWired() {
        // P0-1（D1）：券范围「读」已下放到 AUTHENTICATED，不再属于匠人域
        assertThat(matchesAny(SecurityPaths.artisanMatchers(), HttpMethod.GET, "/api/v1/shops/S-DEV-01/coupon-scopes")).isFalse();
        assertThat(matchesAny(SecurityPaths.artisanMatchers(), HttpMethod.GET, "/api/v1/shops/S-DEV-01/coupon-scopes/1")).isFalse();
        assertThat(matchesAny(SecurityPaths.authenticatedMatchers(), HttpMethod.GET, "/api/v1/shops/S-DEV-01/coupon-scopes")).isTrue();
        assertThat(matchesAny(SecurityPaths.authenticatedMatchers(), HttpMethod.GET, "/api/v1/shops/S-DEV-01/coupon-scopes/1")).isTrue();
        // 券范围「写」仍在匠人域
        assertThat(matchesAny(SecurityPaths.artisanMatchers(), HttpMethod.PUT, "/api/v1/shops/S-DEV-01/coupon-scopes/1")).isTrue();
        assertThat(matchesAny(SecurityPaths.artisanMatchers(), HttpMethod.GET, "/api/v1/products/1001/profile")).isTrue();
        // Batch 1 的读入口仍在同一组；P1 新增的店铺列表也落在 GET /merchant/**
        assertThat(matchesAny(SecurityPaths.artisanMatchers(), HttpMethod.GET, "/api/v1/merchant/shop")).isTrue();
        assertThat(matchesAny(SecurityPaths.artisanMatchers(), HttpMethod.GET, "/api/v1/merchant/shops")).isTrue();
        assertThat(matchesAny(SecurityPaths.artisanMatchers(), HttpMethod.GET, "/api/v1/merchant/shops/S1/profile")).isTrue();
        // P1：三条写路由（店铺基础资料 / 店铺装修 / 作品装修）
        assertThat(matchesAny(SecurityPaths.artisanMatchers(), HttpMethod.PATCH, "/api/v1/shops/S-DEV-01")).isTrue();
        assertThat(matchesAny(SecurityPaths.artisanMatchers(), HttpMethod.PATCH, "/api/v1/shops/S-DEV-01/profile")).isTrue();
        assertThat(matchesAny(SecurityPaths.artisanMatchers(), HttpMethod.PATCH, "/api/v1/products/1001/profile")).isTrue();
    }

    @Test
    @DisplayName("P2-11：商品写路由已进匠人域，C 端读仍是 PUBLIC")
    void productWritesWiredInP2() {
        // P2 起商品写必须走角色门；归属（这家店是不是你的）由 ShopGuard 在服务层判定
        assertThat(matchesAny(SecurityPaths.artisanMatchers(), HttpMethod.POST, "/api/v1/products")).isTrue();
        assertThat(matchesAny(SecurityPaths.artisanMatchers(), HttpMethod.PATCH, "/api/v1/products/1001")).isTrue();
        assertThat(matchesAny(SecurityPaths.artisanMatchers(), HttpMethod.DELETE, "/api/v1/products/1001")).isTrue();
        assertThat(matchesAny(SecurityPaths.artisanMatchers(), HttpMethod.POST, "/api/v1/products/1001/status")).isTrue();
        // 管理端列表/详情落在 GET /merchant/**；C 端详情不能被带进匠人域
        assertThat(matchesAny(SecurityPaths.artisanMatchers(), HttpMethod.GET, "/api/v1/merchant/shops/S1/products")).isTrue();
        assertThat(SecurityPaths.isPublic(request(HttpMethod.GET, "/api/v1/products/1001"))).isTrue();
        assertThat(matchesAny(SecurityPaths.artisanMatchers(), HttpMethod.GET, "/api/v1/products/1001")).isFalse();
        // 动作子路径不能被 GET 放行（避免"用读方法触发写"）
        assertThat(matchesAny(SecurityPaths.artisanMatchers(), HttpMethod.GET, "/api/v1/products/1001/status")).isFalse();
    }

    @Test
    @DisplayName("方法与路径都要匹配：POST 券范围不会被 GET/PUT 的 matcher 放行")
    void methodMustMatchToo() {
        assertThat(matchesAny(SecurityPaths.artisanMatchers(), HttpMethod.POST, "/api/v1/shops/S-DEV-01/coupon-scopes")).isFalse();
        assertThat(matchesAny(SecurityPaths.artisanMatchers(), HttpMethod.DELETE, "/api/v1/shops/S-DEV-01/coupon-scopes/1")).isFalse();
    }
}
