package com.zhichi.zhichibackend.config;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.mock.web.MockHttpServletRequest;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.io.InputStream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 契约路由的 matcher 层鉴权审计（T-OPT / D7）。
 *
 * <p>为什么需要它：{@code scripts/contract-check.mjs} 原先把 41 条受保护占位路由
 * 各打两轮（无 token → 401、带 token → 501），共 120 次请求，其中"无 token 必须 401"
 * 这一轮完全可以在 matcher 层用零成本断言替代。改为抽样后，**每条路由仍必须有一条
 * 确定的鉴权依据**——本类就是那 41 条的依据，逐条断言"落在受保护分区"。
 *
 * <p>清单来源：{@code src/test/resources/contract-routes.json}，与 Node 脚本同一份文件，
 * 避免两边各维护一份导致口径漂移。数量断言（1 公开占位 / 41 受保护占位，P1 + B 线后）保证
 * 清单被改坏时立刻失败，而不是"少断言几条也算过"。
 *
 * <p>边界：本类只读 matcher 声明，不启动 Spring 上下文、不连库、不发 HTTP。
 */
class SecurityPathsStubAuditTest {

    private static final String ROUTES_RESOURCE = "/contract-routes.json";

    private static JsonNode loadRoutes() throws Exception {
        try (InputStream in = SecurityPathsStubAuditTest.class.getResourceAsStream(ROUTES_RESOURCE)) {
            assertThat(in)
                    .as("测试资源 %s 必须存在（与 scripts/contract-check.mjs 共用）", ROUTES_RESOURCE)
                    .isNotNull();
            return new ObjectMapper().readTree(in);
        }
    }

    private static MockHttpServletRequest request(String method, String path) {
        String uri = "/api/v1" + path;
        MockHttpServletRequest req = new MockHttpServletRequest(method, uri);
        req.setRequestURI(uri);
        req.setServletPath(uri);
        return req;
    }

    @Test
    @DisplayName("契约清单数量：公开占位 0 / 受保护占位 0 / 已实现登录态 118 / 公开资源 2（P0-1 读侧后 135 总数口径）")
    void routeCounts() throws Exception {
        JsonNode routes = loadRoutes();
        // W6-2（2026-11-16）：12 条由"受保护占位"迁入"已实现"（bind-phone / 足迹 4 / 会话 5 / 店铺留言 2），
        // POST /auth/login/wechat 由"公开占位"迁入"公开资源"（缺 code → 400/40001）；
        // W6-3（2026-11-16）：券域 6 条写路由由"受保护占位"迁入"已实现"（模板 4 + 领券 1 + 店铺范围 1），
        // 其中 4 条模板写同时进 ADMIN 分区（角色门 + 仅写 step-up），因此无 token 一律 401/40101；
        // W6-4（2026-11-16）：删 1 条对外核销路由（F-04，135 → 134）+ 新增 1 条 Mock 支付
        // （POST /orders/{no}/mock-pay，仅非生产注册，134 → 135），总数回到 135；
        // 三条订单写（下单/状态/改单）由"受保护占位"迁入"已实现登录态"，stubProtected 19 → 15。
        // W6-5（2026-11-16）：评价 3 条（提交 / 待评价列表 / 标记已评价）由"受保护占位"迁入"已实现登录态"，
        // stubProtected 15 → 12、implementedAuth 103 → 106；路由总数不变（135）。
        // W6-6（2026-11-16）：售后 4 条（申请 / 列表 / 详情 / 状态流转）由"受保护占位"迁入"已实现登录态"，
        // stubProtected 12 → 8、implementedAuth 106 → 110；路由总数不变（135）。
        // P0-1（2026-11-16）：最后 8 条读侧占位实装（订单列表/详情/物流 3 + 券模板/详情/我的券/店铺券范围读 5），
        // stubProtected 8 → 0、implementedAuth 110 → 118；路由总数不变（135）。
        assertThat(routes.get("stubPublic").size()).isEqualTo(0);
        assertThat(routes.get("stubProtected").size()).isEqualTo(0);
        assertThat(routes.get("done").size()).isEqualTo(15);
        // B 线（地址 / 购物车 / 收藏）17 条由"受保护占位"转为"已实现"，口径同步登记在
        // scripts/contract-check.mjs 头部与 docs/01-接口契约.md
        // P2 追加 1 条：GET /products/{id}/profile 由占位转实装（归属拒绝 404），
        // 无 token 仍 401/40101，因此归入本组而不是 done（done 要求 200）
        // 第三阶段（2026-11-13）追加 31 条：P2 商品管理 6 + P3 商品审核 3 + P6 公告/活动/设置 22，
        // 全部为"已实现 + 受保护"，无 token 一律 401/40101，因此归入本组，40 → 71
        // P3 剩余三子域（2026-11-14）追加 9 条：入驻待审队列 1 + 店铺审核/资质 4 + 匠人授予/撤销 2
        //   （从 stubProtected 迁入）+ 用户管理 2（GET /admin/accounts 亦从 stubProtected 迁入）+ 审计查询台 1，
        //   71 → 81；stubProtected 40 → 37
        assertThat(routes.get("implementedAuth").size()).isEqualTo(118);
        // P1 新增类别：公开但样本不存在的资源（媒体读取），单列以免与"已实现 200"混算
        assertThat(routes.get("implementedPublic").size()).isEqualTo(2);
        assertThat(routes.get("expect").get("total").asInt()).isEqualTo(135);
    }

    @Test
    @DisplayName("受保护占位已清零（P0-1 读侧实装后 0 条）")
    void noProtectedStubRemains() throws Exception {
        JsonNode routes = loadRoutes();
        assertThat(routes.get("stubProtected").size()).isEqualTo(0);
    }

    @Test
    @DisplayName("B 线 17 条已实现接口：逐条断言仍落在受保护分区（未误加进公开名单）")
    void personalRoutesStayProtected() throws Exception {
        JsonNode routes = loadRoutes();
        int checked = 0;
        for (JsonNode row : routes.get("implementedAuth")) {
            String method = row.get(0).asString();
            String path = row.get(1).asString();
            boolean personal = path.startsWith("/addresses") || path.startsWith("/cart") || path.startsWith("/favorites");
            if (!personal) {
                continue;
            }
            MockHttpServletRequest req = request(method, path);
            assertThat(SecurityPaths.isPublic(req)).as("%s %s 不得公开", method, path).isFalse();
            assertThat(SecurityPaths.isOptionalAuth(req)).as("%s %s 不得可选认证", method, path).isFalse();
            assertThat(SecurityPaths.isProtected(req)).as("%s %s 必须要求登录", method, path).isTrue();
            checked++;
        }
        assertThat(checked).as("地址 5 + 购物车 6 + 收藏 6").isEqualTo(17);
    }

    @Test
    @DisplayName("公开占位（W6-2 后为 0 条）：逐条断言 isPublic()==true")
    void everyPublicStubIsActuallyPublic() throws Exception {
        JsonNode routes = loadRoutes();
        int checked = 0;
        for (JsonNode row : routes.get("stubPublic")) {
            String method = row.get(0).asString();
            String path = row.get(1).asString();
            MockHttpServletRequest req = request(method, path);

            assertThat(SecurityPaths.isPublic(req))
                    .as("%s %s 必须落在 PUBLIC", method, path)
                    .isTrue();
            assertThat(SecurityPaths.isProtected(req))
                    .as("%s %s 不应受保护", method, path)
                    .isFalse();
            checked++;
        }
        assertThat(checked).isEqualTo(0);
    }

    @Test
    @DisplayName("方法敏感：同一路径换方法不得被 PUBLIC 放行")
    void publicIsMethodSensitive() {
        // 只读店铺形象是公开的，但 PATCH 同一路径不是（P1 才会实装，当前落受保护占位）
        assertThat(SecurityPaths.isPublic(request(HttpMethod.GET.name(), "/shops/S1/profile"))).isTrue();
        assertThat(SecurityPaths.isPublic(request(HttpMethod.PATCH.name(), "/shops/S1/profile"))).isFalse();
        // 商品详情公开，但评论提交不公开
        assertThat(SecurityPaths.isPublic(request(HttpMethod.GET.name(), "/products/1001"))).isTrue();
        assertThat(SecurityPaths.isPublic(request(HttpMethod.POST.name(), "/products/1001"))).isFalse();
    }
}
