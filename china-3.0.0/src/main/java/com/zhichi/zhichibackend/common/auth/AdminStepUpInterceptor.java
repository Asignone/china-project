package com.zhichi.zhichibackend.common.auth;

import com.zhichi.zhichibackend.common.exception.BizException;
import com.zhichi.zhichibackend.common.exception.ErrorCode;
import com.zhichi.zhichibackend.config.AuthProperties;
import com.zhichi.zhichibackend.module.auth.mapper.AdminStepUpMapper;
import com.zhichi.zhichibackend.module.auth.mapper.AuthUserMapper;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

import java.util.List;

/**
 * 管理员 step-up 拦截器（T0-6，W5 Stage 1 扩围）。
 *
 * <p>作用范围由 {@code WebConfig} 注册：{@code /api/v1/admin/**} 与
 * {@code /api/v1/auth/artisan/**}（授予/撤销匠人身份）。
 *
 * <p><b>五步校验顺序固定</b>（错序会给出错误的状态码）：
 * <ol>
 *   <li>上下文必须是 {@link JwtAuthenticationToken} → 401/40101；</li>
 *   <li>{@code rol} 含 admin → 403/40301；</li>
 *   <li>{@link AccountStatusStore#isActive} → 401/40105；</li>
 *   <li>{@code user_role} 仍含 admin（5m 缓存，撤销时 evict）→ 403/40301；</li>
 *   <li>step-up 记录存在（{@code user_id + jti}）、未过期、未撤销 → 否则 403/40302。</li>
 * </ol>
 *
 * <p>关键设计：
 * <ul>
 *   <li><b>第 2、4 步都判角色</b>：第 2 步看 token 里的 {@code rol}（快照），第 4 步看库（实时）；
 *       这样"token 里的 admin 被撤销"能在 5m 内失效，且 S-06 可验证。</li>
 *   <li><b>不读任何请求参数</b>：身份只取自已验签的 SecurityContext。</li>
 *   <li><b>不拦 4 条 {@code /auth/admin-verify}</b>：它们不在两个前缀下，天然不拦（否则死锁）。</li>
 *   <li><b>只管"再加一道"</b>：RBAC 仍由 {@code SecurityConfig} + 控制器 + 服务层判定，
 *       step-up 通过不代表角色足够，反之亦然。</li>
 * </ul>
 */
@Component
public class AdminStepUpInterceptor implements HandlerInterceptor {

    private static final Logger log = LoggerFactory.getLogger(AdminStepUpInterceptor.class);

    private static final String ROLE_ADMIN = "admin";

    private final AdminStepUpMapper stepUpMapper;
    private final AuthUserMapper userMapper;
    private final AccountStatusStore accountStatusStore;
    private final AuthProperties authProperties;

    public AdminStepUpInterceptor(AdminStepUpMapper stepUpMapper,
                                  AuthUserMapper userMapper,
                                  AccountStatusStore accountStatusStore,
                                  AuthProperties authProperties) {
        this.stepUpMapper = stepUpMapper;
        this.userMapper = userMapper;
        this.accountStatusStore = accountStatusStore;
        this.authProperties = authProperties;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        // ① 必须是 JWT 身份
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (!(authentication instanceof JwtAuthenticationToken jwtAuth)) {
            throw new BizException(ErrorCode.UNAUTHORIZED);
        }

        // ② token 里的 rol 必须含 admin
        if (!hasAdminAuthority(jwtAuth)) {
            throw new BizException(ErrorCode.FORBIDDEN);
        }

        long userId;
        try {
            userId = Long.parseLong(jwtAuth.getName());
        } catch (NumberFormatException e) {
            throw new BizException(ErrorCode.UNAUTHORIZED);
        }

        // ③ 账号仍可用（fail-closed）
        if (!accountStatusStore.isActive(userId)) {
            throw new BizException(ErrorCode.ACCOUNT_DISABLED);
        }

        // ④ 库中 user_role 仍含 admin（token 快照可能滞后）
        List<String> dbRoles = userMapper.selectRoles(userId);
        if (dbRoles == null || !dbRoles.contains(ROLE_ADMIN)) {
            throw new BizException(ErrorCode.FORBIDDEN);
        }

        // ⑤ step-up 会话有效（未过期、未撤销、绑定当前 jti）
        if (!authProperties.getAdminStepUp().isRequired()) {
            // required=false 表示管理员二次验证被显式关闭（W8 由配置决定，不区分环境）
            return true;
        }
        String jti = jwtAuth.getToken().getId();
        AdminStepUpMapper.AdminStepUpRow session =
                (jti == null || jti.isBlank()) ? null : stepUpMapper.selectValid(userId, jti);
        if (session == null) {
            log.info("管理员请求被拒：无有效 step-up userId={} jti={} path={}", userId, jti, request.getRequestURI());
            throw new BizException(ErrorCode.STEP_UP_REQUIRED);
        }
        return true;
    }

    private static boolean hasAdminAuthority(JwtAuthenticationToken token) {
        for (GrantedAuthority authority : token.getAuthorities()) {
            String value = authority.getAuthority();
            if (("ROLE_ADMIN").equalsIgnoreCase(value) || ("ADMIN").equalsIgnoreCase(value)) {
                return true;
            }
        }
        return false;
    }
}
