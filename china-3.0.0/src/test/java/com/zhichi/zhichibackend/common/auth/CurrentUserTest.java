package com.zhichi.zhichibackend.common.auth;

import com.zhichi.zhichibackend.common.exception.BizException;
import com.zhichi.zhichibackend.common.exception.ErrorCode;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@link CurrentUser} 单测（T0-1，4 条）。
 *
 * <p>不加载 Spring 上下文：只手工维护 {@code SecurityContextHolder}。
 * 原因见 V4 §3.3 —— {@code @SpringBootTest} 需要完整 .env + MySQL，不适合作为守卫单测的入口。
 */
class CurrentUserTest {

    private final CurrentUser currentUser = new CurrentUser();

    @AfterEach
    void clearContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    @DisplayName("① 无上下文 → 401/40101")
    void noContextShouldBeUnauthorized() {
        BizException e = assertThrows(BizException.class, currentUser::id);
        assertEquals(ErrorCode.UNAUTHORIZED, e.getErrorCode());
    }

    @Test
    @DisplayName("② 匿名 token → 401/40101（不得当成已登录）")
    void anonymousShouldBeUnauthorized() {
        AnonymousAuthenticationToken anonymous = new AnonymousAuthenticationToken(
                "anonymous-key", "anonymousUser",
                List.of(new SimpleGrantedAuthority("ROLE_ANONYMOUS")));
        setAuthentication(anonymous);

        BizException e = assertThrows(BizException.class, currentUser::id);
        assertEquals(ErrorCode.UNAUTHORIZED, e.getErrorCode());
    }

    @Test
    @DisplayName("③ 正常凭证 → id / userNo / roles 正确")
    void validTokenShouldExposeIdentity() {
        Jwt jwt = Jwt.withTokenValue("fake-token")
                .header("alg", "HS256")
                .subject("118")
                .claim("uno", "T100002")
                .claim("rol", List.of("artisan", "customer"))
                .claim("jti", "jti-0001")
                .build();
        setAuthentication(new JwtAuthenticationToken(jwt, authorities("ROLE_ARTISAN", "ROLE_CUSTOMER"), "118"));

        assertEquals(118L, currentUser.id());
        assertEquals("T100002", currentUser.userNo());
        assertEquals(List.of("artisan", "customer"), currentUser.roles());
        assertTrue(currentUser.hasRole("artisan"));
        assertTrue(currentUser.hasRole("ARTISAN"), "角色判定应大小写不敏感");
        assertFalse(currentUser.hasRole("admin"));
        assertFalse(currentUser.hasRole(null));
        assertEquals("jti-0001", currentUser.jti());
    }

    @Test
    @DisplayName("④ jti 缺失 → 401/40102（不是 40101）")
    void missingJtiShouldBeTokenInvalid() {
        Jwt jwt = Jwt.withTokenValue("fake-token")
                .header("alg", "HS256")
                .subject("118")
                .claim("rol", List.of("artisan"))
                .build();
        setAuthentication(new JwtAuthenticationToken(jwt, authorities("ROLE_ARTISAN"), "118"));

        BizException e = assertThrows(BizException.class, currentUser::jti);
        assertEquals(ErrorCode.TOKEN_INVALID, e.getErrorCode());
    }

    private static void setAuthentication(org.springframework.security.core.Authentication authentication) {
        SecurityContext context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(authentication);
        SecurityContextHolder.setContext(context);
    }

    private static List<GrantedAuthority> authorities(String... names) {
        return java.util.Arrays.stream(names)
                .map(SimpleGrantedAuthority::new)
                .map(a -> (GrantedAuthority) a)
                .toList();
    }
}
