package com.zhichi.zhichibackend.config;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpMethod;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.security.web.util.matcher.RequestMatcher;

import java.util.List;

/**
 * 接口访问模式清单（唯一事实来源）。
 *
 * <p>对应技术方案 V2.1.1 §9.3 / §1.1，三种模式：
 * <ul>
 *   <li><b>PUBLIC</b>：无需身份，任何 token 失败都匿名放行，永不返回 401（Q2 决策）</li>
 *   <li><b>OPTIONAL_AUTH</b>：无身份合法、有身份则返回更多内容（当前仅 {@code GET /auth/session}）</li>
 *   <li><b>PROTECTED</b>：其余全部 {@code /api/**}，必须通过 {@code authenticated()} + 角色校验</li>
 * </ul>
 *
 * <p>本类同时被 SecurityFilterChain 与后续 JwtAuthenticationFilter（T10）复用，
 * 避免两处各写一份路径导致口径漂移。新增公开接口必须只改这里。
 *
 * <p>计数口径：PUBLIC = 20 个 matcher（既有公开业务 14 条 + auth 登录前置 3 条 + Batch 2 的
 * {@code GET /shops/{sid}/profile} 1 条 + P1 的 {@code GET /media/**} 1 条 +
 * {@code GET /shops/{sid}/messages} 1 条），一条路由一个 matcher；
 * {@code GET /auth/session} 属 OPTIONAL_AUTH、{@code /actuator/health} 在 {@code /api/v1} 之外，均不计入。
 */
public final class SecurityPaths {

    private SecurityPaths() {
    }

    /** 一条路由匹配规则：HTTP 方法 + 路径模式（单段 {@code {x}} 不会跨段匹配）。 */
    public record Route(HttpMethod method, String pattern) {
    }

    /** PUBLIC：无 token 也正常返回业务数据；失败 token 一律按匿名处理。 */
    private static final List<Route> PUBLIC = List.of(
            // —— 既有 14 个 matcher（覆盖 14 条公开路由）——
            new Route(HttpMethod.GET, "/api/v1/catalog/**"),
            new Route(HttpMethod.GET, "/api/v1/products"),
            new Route(HttpMethod.GET, "/api/v1/products/{id}"),
            new Route(HttpMethod.GET, "/api/v1/products/{id}/related"),
            new Route(HttpMethod.GET, "/api/v1/products/similar"),
            new Route(HttpMethod.GET, "/api/v1/products/{id}/reviews"),
            // 方案 §9.3 遗漏本条：{id} 只匹配单段，/trace/** 不覆盖 /products/{id}/trace，
            // 而 §6.1#5、§C-01 与既有 62 条冒烟均要求它公开，故补齐（详见交付说明"方案差异"）
            new Route(HttpMethod.GET, "/api/v1/products/{id}/trace"),
            new Route(HttpMethod.GET, "/api/v1/shops"),
            new Route(HttpMethod.GET, "/api/v1/shops/{sid}"),
            new Route(HttpMethod.GET, "/api/v1/shops/{sid}/products"),
            // 店铺留言板是店铺页的公开区（与 /shops/{sid} 同级内容）：
            // 未登录也要能看，发留言才需要登录。只读，且只返回该店铺会话内的消息。
            new Route(HttpMethod.GET, "/api/v1/shops/{sid}/messages"),
            new Route(HttpMethod.GET, "/api/v1/trace/**"),
            new Route(HttpMethod.GET, "/api/v1/ads/home/hero"),
            new Route(HttpMethod.GET, "/api/v1/ads/live"),
            new Route(HttpMethod.POST, "/api/v1/ads/events"),
            // —— P1 新增 auth 公开路由（登录前置，必须匿名可达）——
            new Route(HttpMethod.POST, "/api/v1/auth/sms-code"),
            new Route(HttpMethod.POST, "/api/v1/auth/login/phone"),
            // 微信登录本期仍为 501 占位，但前端以 auth:false 调用；放行才能保持 501 语义
            new Route(HttpMethod.POST, "/api/v1/auth/login/wechat"),
            // —— Batch 2（T0-9）：店铺形象是公开数据（技术方案 §7.3 B 段）——
            // 无 token 必须能到控制器（当前实现为 501 占位），不是 401
            new Route(HttpMethod.GET, "/api/v1/shops/{sid}/profile"),
            // —— P1：本地媒体读取 ——
            // 店铺封面/头像/介绍图要在未登录时也能显示；实际可读范围由 media_object 登记表限定，
            // 不是"任意文件都能读"（路径规则 + 目录越界断言在 MediaService / LocalFileStorageService）
            new Route(HttpMethod.GET, "/api/v1/media/**")
    );

    /** OPTIONAL_AUTH：无身份合法，有身份则返回账号信息；失败 token 仍匿名放行。 */
    private static final List<Route> OPTIONAL_AUTH = List.of(
            new Route(HttpMethod.GET, "/api/v1/auth/session")
    );

    /**
     * PROTECTED · 仅要求有效身份（不看角色）。
     *
     * <p>登记入驻申请路由（提交 / 我的 / 撤回）：对"任何已登录用户"开放，
     * 归属由服务层按 {@code CurrentUser.id()} 判定，**不接受**请求参数里的 userId。
     *
     * <p>P1 追加媒体写入口：
     * <ul>
     *   <li>{@code POST /media/upload}：顾客头像 / 评价图也要能上传，因此不能放匠人域；</li>
     *   <li>{@code DELETE /media/**}：删除只允许"上传者本人或管理员"，归属判定在
     *       {@code MediaService#delete}（他人资源 404），不靠角色门。</li>
     * </ul>
     */
    private static final List<Route> AUTHENTICATED = List.of(
            new Route(HttpMethod.POST, "/api/v1/shops/applications"),
            new Route(HttpMethod.GET, "/api/v1/shops/applications/mine"),
            new Route(HttpMethod.POST, "/api/v1/shops/applications/{no}/withdraw"),
            new Route(HttpMethod.POST, "/api/v1/media/upload"),
            new Route(HttpMethod.DELETE, "/api/v1/media/**"),
            // —— P0-1（D1 已批准）：店铺券范围「读」下放到任意登录用户 ——
            // 结算是顾客侧动作，需要判断某券是否被某店铺接受；写入（PUT）仍在 ARTISAN_AREA，
            // 归属由 ShopGuard.requireMember 在服务层判定，读权限放宽不等于写权限放宽。
            new Route(HttpMethod.GET, "/api/v1/shops/{sid}/coupon-scopes"),
            new Route(HttpMethod.GET, "/api/v1/shops/{sid}/coupon-scopes/{tplId}")
    );

    /**
     * PROTECTED · 匠人域（ARTISAN 或 ADMIN）。
     *
     * <p>Batch 1（T0-3）放行读入口 {@code GET /merchant/**}；
     * Batch 2（T0-9）追加 4 条：券适用范围 3 条（读 2 + 写 1）与作品装修读 {@code GET /products/{id}/profile}。
     *
     * <p><b>P1 追加 3 条写路由</b>（路由迁移完成后接线）：
     * <ul>
     *   <li>{@code PATCH /shops/{sid}}：基础资料；</li>
     *   <li>{@code PATCH /shops/{sid}/profile}：店铺装修；</li>
     *   <li>{@code PATCH /products/{id}/profile}：作品装修（P2 实装，P1 只迁路径）。</li>
     * </ul>
     * 角色门只回答"是不是匠人"，<b>归属</b>（这家店是不是你的）由 {@code ShopGuard} 在服务层判定，
     * 非成员一律 404。顾客调用这 3 条 → 403/40301（角色门先拦）。
     *
     * <p><b>P2 追加 4 条商品写路由</b>（{@code POST /products} 与作品的生命周期动作）：
     * <ul>
     *   <li>路由级只校验"是不是匠人"，"这家店/这个作品是不是你的"由 {@code ShopGuard} 在服务层判定，
     *       非成员一律 404；</li>
     *   <li>管理端<b>列表/详情</b>放在 {@code GET /merchant/**}（本组第一条已覆盖），
     *       避免与 PUBLIC 的 {@code GET /products/{id}}（单段匹配）撞车——否则未登录访问
     *       {@code /products/manage} 会计入 PUBLIC 却在控制器抛 401，破坏"公共接口永不 401"。</li>
     *   <li>状态迁移收敛为 {@code POST /products/{id}/status}（{@code {to}}），不再一动作一路由。</li>
     * </ul>
     */
    private static final List<Route> ARTISAN_AREA = List.of(
            new Route(HttpMethod.GET, "/api/v1/merchant/**"),
            // —— Batch 2（T0-9）——
            // 券范围「写」仍在匠人域；「读」已按 D1 下放到 AUTHENTICATED（见上）。
            new Route(HttpMethod.PUT, "/api/v1/shops/{sid}/coupon-scopes/{tplId}"),
            new Route(HttpMethod.GET, "/api/v1/products/{id}/profile"),
            // —— P1（路由迁移后接线）——
            new Route(HttpMethod.PATCH, "/api/v1/shops/{sid}"),
            new Route(HttpMethod.PATCH, "/api/v1/shops/{sid}/profile"),
            new Route(HttpMethod.PATCH, "/api/v1/products/{id}/profile"),
            // —— P2：商品管理写（归属仍由 ShopGuard 在服务层判定）——
            new Route(HttpMethod.POST, "/api/v1/products"),
            new Route(HttpMethod.PATCH, "/api/v1/products/{id}"),
            new Route(HttpMethod.DELETE, "/api/v1/products/{id}"),
            new Route(HttpMethod.POST, "/api/v1/products/{id}/status")
    );

    /**
     * PROTECTED · 管理员域（ADMIN）。
     *
     * <p>T0-6 新增：step-up 的 4 条接口本身<b>不能</b>被 step-up 拦截器拦（否则死锁），
     * 但必须要求 {@code admin} 角色——否则普通用户能给自己发码、试码。
     * 拦截器只挂 {@code /api/v1/admin/**}，本组 4 条不在该前缀下，天然不拦。
     *
     * <p>{@code /api/v1/admin/**} 仍由 SecurityConfig 的字符串 matcher 统一要求 ADMIN
     * （该分区既有 GET 也有 POST，用一个前缀 matcher 才能覆盖全部方法）。
     *
     * <p><b>W6-3 新增：券模板 4 条写路由</b>（前端契约把它们放在 {@code /api/v1/coupons/**}，
     * 不在 {@code /admin} 前缀下，必须在这里显式登记，否则任何登录用户都能发券——这正是
     * 审计报告 G-01 指出的分区缺口）。
     * <ul>
     *   <li><b>只登记写方法</b>：同一路径的 GET（C 端浏览可用券）保持"登录态即可"，
     *       不会被误要求 ADMIN；</li>
     *   <li>step-up 另由 {@code WebConfig.STEP_UP_WRITE_ONLY_PATTERNS} 覆盖，
     *       且同样<b>只对写方法生效</b>（理由同上）；</li>
     *   <li>两个门的顺序：先角色（40301）→ 再 step-up（40302），与 {@code /admin/**} 一致。</li>
     * </ul>
     */
    private static final List<Route> ADMIN_AREA = List.of(
            new Route(HttpMethod.POST, "/api/v1/auth/admin-verify/sms-code"),
            new Route(HttpMethod.POST, "/api/v1/auth/admin-verify"),
            new Route(HttpMethod.GET, "/api/v1/auth/admin-verify"),
            new Route(HttpMethod.DELETE, "/api/v1/auth/admin-verify"),
            // —— W6-3：券模板写（ADMIN，另加 step-up）——
            new Route(HttpMethod.POST, "/api/v1/coupons/templates"),
            new Route(HttpMethod.PATCH, "/api/v1/coupons/templates/{id}"),
            new Route(HttpMethod.POST, "/api/v1/coupons/templates/{id}/toggle"),
            new Route(HttpMethod.DELETE, "/api/v1/coupons/templates/{id}")
    );

    private static final RequestMatcher[] PUBLIC_MATCHERS = build(PUBLIC);
    private static final RequestMatcher[] OPTIONAL_AUTH_MATCHERS = build(OPTIONAL_AUTH);
    private static final RequestMatcher[] AUTHENTICATED_MATCHERS = build(AUTHENTICATED);
    private static final RequestMatcher[] ARTISAN_MATCHERS = build(ARTISAN_AREA);
    private static final RequestMatcher[] ADMIN_MATCHERS = build(ADMIN_AREA);

    /** 供 SecurityFilterChain 使用（Spring Security 7 已移除 AntPathRequestMatcher）。 */
    public static RequestMatcher[] publicMatchers() {
        return PUBLIC_MATCHERS.clone();
    }

    /** 供 SecurityFilterChain 使用。 */
    public static RequestMatcher[] optionalAuthMatchers() {
        return OPTIONAL_AUTH_MATCHERS.clone();
    }

    /** Batch 1：仅要求登录态的受保护路由。 */
    public static RequestMatcher[] authenticatedMatchers() {
        return AUTHENTICATED_MATCHERS.clone();
    }

    /** Batch 1：匠人域路由（ARTISAN / ADMIN）。 */
    public static RequestMatcher[] artisanMatchers() {
        return ARTISAN_MATCHERS.clone();
    }

    /** T0-6：step-up 自身 4 条路由（ADMIN）。 */
    public static RequestMatcher[] adminMatchers() {
        return ADMIN_MATCHERS.clone();
    }

    /** 供 JwtAuthenticationFilter（T10）判定"是否允许匿名"使用。 */
    public static boolean isPublic(HttpServletRequest request) {
        return matchesAny(PUBLIC_MATCHERS, request);
    }

    /** 供 JwtAuthenticationFilter（T10）判定"是否可选认证"使用。 */
    public static boolean isOptionalAuth(HttpServletRequest request) {
        return matchesAny(OPTIONAL_AUTH_MATCHERS, request);
    }

    /** 既非 PUBLIC 也非 OPTIONAL_AUTH → 受保护。 */
    public static boolean isProtected(HttpServletRequest request) {
        return !isPublic(request) && !isOptionalAuth(request);
    }

    private static RequestMatcher[] build(List<Route> routes) {
        return routes.stream()
                .map(r -> PathPatternRequestMatcher.withDefaults().matcher(r.method(), r.pattern()))
                .toArray(RequestMatcher[]::new);
    }

    private static boolean matchesAny(RequestMatcher[] matchers, HttpServletRequest request) {
        for (RequestMatcher matcher : matchers) {
            if (matcher.matches(request)) {
                return true;
            }
        }
        return false;
    }
}
