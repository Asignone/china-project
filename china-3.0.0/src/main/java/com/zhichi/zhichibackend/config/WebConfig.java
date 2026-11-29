package com.zhichi.zhichibackend.config;

import com.zhichi.zhichibackend.common.auth.AdminStepUpInterceptor;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.CorsRegistry;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import java.util.List;

/**
 * Web 配置。
 *
 * <p>CORS 仅用于本地联调（微信开发者工具勾选「不校验合法域名」时其实不需要，
 * 但浏览器 / Apifox 直接调试时有用）。生产环境应在网关层收敛白名单。
 *
 * <p>T0-6：把 {@link AdminStepUpInterceptor} 挂到 {@code /api/v1/admin/**}。
 * <b>不包含</b> {@code /api/v1/auth/admin-verify} 4 条——它们不在该前缀下，
 * 天然不被拦截（拦截自己会导致"验证前就被要求已验证"的死锁）。
 *
 * <p>为什么拦截器而不是再写一个 Filter：它需要已建好的 SecurityContext 与 MVC 的
 * 异常出口（{@code @RestControllerAdvice} 统一把 BizException 转成
 * {@code {code,message,data,timestamp}}）。Filter 阶段抛异常只能自己写响应体，
 * 与既有 87 条路由的错误结构会产生第二套实现。
 */
@Configuration
public class WebConfig implements WebMvcConfigurer {

    /**
     * Step-up 拦截器覆盖的路径（W5 Stage 1.1 抽为常量）。
     *
     * <p>抽出来的唯一理由是<b>可测</b>：路径注册一旦漏写，step-up 会<b>静默失效</b>——
     * 接口照常返回 200，没有任何报错。把它变成常量后，{@code StepUpCoverageTest}
     * 可以拿真实 {@code RequestMappingHandlerMapping} 里的路由逐个比对，
     * 新增 artisan 类接口却忘了登记时，测试直接失败。
     *
     * <p>不要在这里加"看起来相关"的宽前缀（如 {@code /api/v1/auth/**}）：
     * 会把 {@code /auth/admin-verify/*} 也拦进去，导致 step-up 的入口自身被要求 step-up（死锁）。
     */
    public static final List<String> STEP_UP_PATH_PATTERNS = List.of(
            "/api/v1/admin/**",
            "/api/v1/auth/artisan/**"
    );

    /**
     * Step-up 覆盖的"仅写方法"路径（W6-3：券模板写）。
     *
     * <p><b>为什么不并进 {@link #STEP_UP_PATH_PATTERNS}</b>：那组是按路径整体生效的，
     * 而券模板的 GET 是 C 端浏览可用券的入口，不能被要求管理员二次验证。
     * 因此这组路径交给 {@link MutatingOnlyStepUpInterceptor}——同一份五步校验，
     * 只在 POST/PUT/PATCH/DELETE 上触发。
     *
     * <p>通配符口径：{@code /coupons/templates} 与 {@code /coupons/templates/{id}} 分别是
     * 列表与单条；{@code /{id}/toggle} 显式列出（{@code *} 只匹配单段，覆盖不到两段路径）。
     */
    public static final List<String> STEP_UP_WRITE_ONLY_PATTERNS = List.of(
            "/api/v1/coupons/templates",
            "/api/v1/coupons/templates/*",
            "/api/v1/coupons/templates/*/toggle"
    );

    private final AdminStepUpInterceptor adminStepUpInterceptor;
    private final CorsProperties corsProperties;

    public WebConfig(AdminStepUpInterceptor adminStepUpInterceptor, CorsProperties corsProperties) {
        this.adminStepUpInterceptor = adminStepUpInterceptor;
        this.corsProperties = corsProperties;
    }

    /**
     * CORS 只允许显式清单（W5 Stage 0）。
     *
     * <p>原实现是 {@code allowedOriginPatterns("*")}：任意站点都能在浏览器里调本 API。
     * 现在改为按 {@link CorsProperties} 逐个列出，且生产环境由 {@link StartupGuard}
     * 强制"非空 + 不含通配符"，不允许用 {@code *} 掩盖跨域问题。
     *
     * <p>不使用 {@code allowCredentials(true)}：认证走 {@code Authorization: Bearer}，
     * 不依赖 Cookie；开启凭据反而扩大 CSRF 面。
     */
    @Override
    public void addCorsMappings(CorsRegistry registry) {
        registry.addMapping("/api/**")
                .allowedOrigins(corsProperties.origins().toArray(new String[0]))
                .allowedMethods("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS")
                .allowedHeaders("*")
                .maxAge(3600);
    }

    /**
     * 顺序约定：step-up 是"管理员身份的第二道门"，必须在 Spring Security 的
     * {@code AuthorizationFilter}（角色门）之后执行——MVC 拦截器天然在过滤器链之后，
     * 因此这里得到的状态码顺序就是 G7 要求的 401 → 40301 → 40105 → 40301 → 40302。
     *
     * <p>W5 Stage 1 起把 {@code /api/v1/auth/artisan/**} 一并纳入：授予/撤销匠人身份
     * 属于"改变他人权限"的高危动作，只靠 token 里的 {@code rol} 快照不够，
     * 必须再验一次当前 jti 的 step-up 会话。RBAC 仍由控制器与服务层各自判定，
     * step-up 只做"再加一道"，不替代角色检查。
     */
    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(adminStepUpInterceptor)
                .addPathPatterns(STEP_UP_PATH_PATTERNS);
        // W6-3：券模板写（同一路径的 GET 不能被要求 step-up）
        registry.addInterceptor(new MutatingOnlyStepUpInterceptor(adminStepUpInterceptor))
                .addPathPatterns(STEP_UP_WRITE_ONLY_PATTERNS);
    }
}
