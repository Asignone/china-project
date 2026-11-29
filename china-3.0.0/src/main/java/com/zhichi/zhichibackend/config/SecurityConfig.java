package com.zhichi.zhichibackend.config;

import com.zhichi.zhichibackend.common.auth.JwtAuthenticationFilter;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

import java.util.List;

/**
 * Spring Security 基础配置（P1 / T02）。
 *
 * <p>只建"骨架"：过滤器链、三种访问模式、无状态会话、CSRF 关闭、401/403 统一响应体、CORS。
 * <b>不含</b> JWT 过滤器（T10）、登录/验证码/加密（T08/T09）——本期尚未有认证入口，
 * 因此受保护接口一律 401/40101，这是预期行为。
 *
 * <p>三条与既有业务共存的关键约定：
 * <ol>
 *   <li>不启用 {@code oauth2ResourceServer()}：Bearer 过滤器由自建 JWT Filter 取代，
 *       否则 permitAll 路径上的失效 token 会被拦成 401，违反 Q2 决策。</li>
 *   <li>CORS 必须由 {@link CorsConfigurationSource} Bean 提供：Security 过滤器链在
 *       DispatcherServlet 之前执行，{@code WebConfig} 里的 MVC {@code CorsRegistry} 管不到它。</li>
 *   <li>CSRF 关闭：纯 Bearer + 无 Cookie 会话的 JSON API，无 CSRF 攻击面。</li>
 * </ol>
 */
@Configuration
@EnableWebSecurity
public class SecurityConfig {

    private final RestAuthenticationEntryPoint authenticationEntryPoint;
    private final RestAccessDeniedHandler accessDeniedHandler;
    private final JwtAuthenticationFilter jwtAuthenticationFilter;

    public SecurityConfig(RestAuthenticationEntryPoint authenticationEntryPoint,
                          RestAccessDeniedHandler accessDeniedHandler,
                          JwtAuthenticationFilter jwtAuthenticationFilter) {
        this.authenticationEntryPoint = authenticationEntryPoint;
        this.accessDeniedHandler = accessDeniedHandler;
        this.jwtAuthenticationFilter = jwtAuthenticationFilter;
    }

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
        http
                // 无 Cookie 会话 → 关闭 CSRF，否则小程序所有 POST/PATCH 都会被拦成 403
                .csrf(AbstractHttpConfigurer::disable)
                .cors(Customizer.withDefaults())
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .formLogin(AbstractHttpConfigurer::disable)
                .httpBasic(AbstractHttpConfigurer::disable)
                // 默认 LogoutFilter 对无状态 API 无意义，且会与 /auth/logout 的语义混淆
                .logout(AbstractHttpConfigurer::disable)
                .requestCache(AbstractHttpConfigurer::disable)
                .authorizeHttpRequests(a -> a
                        // PUBLIC：14 条既有路由 + 4 条 auth 登录前置（见 SecurityPaths）
                        .requestMatchers(SecurityPaths.publicMatchers()).permitAll()
                        // OPTIONAL_AUTH：无身份合法，有身份才返回账号信息
                        .requestMatchers(SecurityPaths.optionalAuthMatchers()).permitAll()
                        // 运维探针，与业务前缀无关
                        .requestMatchers("/actuator/health").permitAll()
                        // 错误转发：不放行会把 404/500 变成 401，误导前端与巡检脚本
                        .requestMatchers("/error").permitAll()
                        // Batch 1（T0-3）：入驻申请两条，仅要求登录态；归属由服务层按当前身份判定
                        .requestMatchers(SecurityPaths.authenticatedMatchers()).authenticated()
                        // Batch 1（T0-3）匠人域读入口 + Batch 2（T0-9）券范围 3 条与作品装修读
                        // 未接线的 PATCH /shops/{sid}、PATCH /products/{id} 仍走 anyRequest → 501 占位
                        .requestMatchers(SecurityPaths.artisanMatchers()).hasAnyRole("ARTISAN", "ADMIN")
                        // T0-6：step-up 自身 4 条。必须是 ADMIN，否则普通用户能给自己发码/试码；
                        // 又因为它不在 /admin/** 下，AdminStepUpInterceptor 不会拦它（避免死锁）
                        .requestMatchers(SecurityPaths.adminMatchers()).hasRole("ADMIN")
                        // 后台接口：角色由 JWT 的 rol claim 映射为 ROLE_ADMIN（JwtAuthenticationFilter）
                        .requestMatchers("/api/v1/admin/**").hasRole("ADMIN")
                        // 其余全部受保护
                        .anyRequest().authenticated())
                .exceptionHandling(e -> e
                        .authenticationEntryPoint(authenticationEntryPoint)   // 401 / 40101
                        .accessDeniedHandler(accessDeniedHandler))            // 403 / 40301
                // 认证过滤器必须排在授权之前；它只建上下文/拦认证失败，不做授权
                .addFilterBefore(jwtAuthenticationFilter, UsernamePasswordAuthenticationFilter.class);
        return http.build();
    }

    /**
     * 阻止 Boot 把这个 Filter 再次注册到 Servlet 容器。
     *
     * <p>{@code JwtAuthenticationFilter} 是 {@code @Component}（需要注入依赖），
     * 而 Boot 会把所有 {@code Filter} Bean 自动挂到容器过滤器链上——那样每个请求会跑两遍
     * （容器一次 + Security 链一次）。这里显式关闭自动注册，只保留 Security 链内的一次。
     */
    @Bean
    public FilterRegistrationBean<JwtAuthenticationFilter> jwtAuthenticationFilterRegistration(
            JwtAuthenticationFilter filter) {
        FilterRegistrationBean<JwtAuthenticationFilter> registration = new FilterRegistrationBean<>(filter);
        registration.setEnabled(false);
        return registration;
    }

    /**
     * 与 {@code WebConfig} 的 MVC CORS 策略保持一致，但作用在 Security 过滤器链上。
     *
     * <p>两处配置可共存：Security 的 CorsFilter 先写响应头，MVC 侧检测到已存在同名头会跳过，
     * 不会出现重复的 {@code Access-Control-Allow-Origin}。
     *
     * <p>W5 Stage 0：来源清单改为读 {@link CorsProperties}，与 MVC 侧共用同一份配置，
     * 杜绝"两处写法漂移导致某一侧仍然全放开"。
     */
    @Bean
    public CorsConfigurationSource corsConfigurationSource(CorsProperties corsProperties) {
        CorsConfiguration configuration = new CorsConfiguration();
        configuration.setAllowedOrigins(corsProperties.origins());
        configuration.setAllowedMethods(List.of("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"));
        configuration.setAllowedHeaders(List.of("*"));
        configuration.setMaxAge(3600L);

        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/api/**", configuration);
        return source;
    }
}
