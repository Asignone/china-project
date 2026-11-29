package com.zhichi.zhichibackend.common.auth;

import com.zhichi.zhichibackend.common.exception.BizException;
import com.zhichi.zhichibackend.common.exception.ErrorCode;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * {@link Identity} 的唯一生产实现（T0-1）。
 *
 * <p>身份<b>只</b>来自已验签的 {@code SecurityContext}（{@code JwtAuthenticationToken}）：
 * <ul>
 *   <li>不读 {@code HttpServletRequest} 的任何参数 / header / body —— 因此不存在"传 userId 冒充他人"的入口；</li>
 *   <li>必须显式判 {@code instanceof JwtAuthenticationToken}：permitAll 路径下 Spring 注入的是
 *       {@code AnonymousAuthenticationToken}，只判 {@code != null} 会把匿名当成已登录；</li>
 *   <li>取不到合法身份一律抛 {@link ErrorCode#UNAUTHORIZED}（fail-closed），返回 0 或 null 会静默越权。</li>
 * </ul>
 *
 * <p>本类不做授权判断：角色是否够用由 {@code SecurityConfig} 的 matcher 与 {@code ShopGuard} 决定。
 */
@Component
public class CurrentUser implements Identity {

    private static final String CLAIM_USER_NO = "uno";
    private static final String CLAIM_ROLES = "rol";

    @Override
    public long id() {
        String subject = jwt().getName();
        try {
            return Long.parseLong(subject);
        } catch (NumberFormatException e) {
            // sub 不是数字说明凭证内容异常，按未认证处理（不暴露内部细节）
            throw new BizException(ErrorCode.UNAUTHORIZED);
        }
    }

    @Override
    public String userNo() {
        String uno = jwt().getToken().getClaimAsString(CLAIM_USER_NO);
        return uno == null ? "" : uno;
    }

    @Override
    public List<String> roles() {
        List<String> fromClaim = jwt().getToken().getClaimAsStringList(CLAIM_ROLES);
        if (fromClaim != null) {
            return List.copyOf(fromClaim);
        }
        // 兜底：过滤器把 rol 映射成 ROLE_* 权限，claim 缺失时从权限反推（保持只读语义）
        List<String> roles = new ArrayList<>();
        for (GrantedAuthority authority : jwt().getAuthorities()) {
            String name = authority.getAuthority();
            if (name != null && name.startsWith("ROLE_")) {
                roles.add(name.substring("ROLE_".length()).toLowerCase(Locale.ROOT));
            }
        }
        return List.copyOf(roles);
    }

    @Override
    public boolean hasRole(String role) {
        if (role == null || role.isBlank()) {
            return false;
        }
        String target = role.trim();
        for (String candidate : roles()) {
            if (candidate != null && candidate.equalsIgnoreCase(target)) {
                return true;
            }
        }
        return false;
    }

    @Override
    public String jti() {
        String jti = jwt().getToken().getId();
        if (jti == null || jti.isBlank()) {
            // 无 jti 的凭证无法与 step-up 会话绑定，视为凭证非法（40102），不是"未登录"
            throw new BizException(ErrorCode.TOKEN_INVALID);
        }
        return jti;
    }

    /** 取当前 JWT 凭证；非 JWT 上下文（未携带 / 匿名 / 已被清空）一律 401。 */
    private static JwtAuthenticationToken jwt() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (!(authentication instanceof JwtAuthenticationToken token)) {
            throw new BizException(ErrorCode.UNAUTHORIZED);
        }
        return token;
    }

    /** 供需要原始 {@link Jwt} 的场景（如 step-up 绑定）复用，仍不暴露 token 字符串。 */
    Jwt rawJwt() {
        return jwt().getToken();
    }
}
