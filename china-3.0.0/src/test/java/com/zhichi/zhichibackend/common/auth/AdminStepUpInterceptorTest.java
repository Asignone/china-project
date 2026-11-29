package com.zhichi.zhichibackend.common.auth;

import com.zhichi.zhichibackend.common.exception.BizException;
import com.zhichi.zhichibackend.common.exception.ErrorCode;
import com.zhichi.zhichibackend.config.AuthProperties;
import com.zhichi.zhichibackend.config.TestGuards;
import com.zhichi.zhichibackend.module.auth.mapper.AdminStepUpMapper;
import com.zhichi.zhichibackend.module.auth.mapper.AuthUserMapper;
import com.zhichi.zhichibackend.module.auth.mapper.UserAccountStatusMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

import java.time.Instant;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@link AdminStepUpInterceptor} 单测（W5 Stage 1 / S1-4）。
 *
 * <p>本轮把 {@code /auth/artisan/grant|revoke} 纳入 step-up。这条改造的验收点不是
 * "拦截器能跑"，而是四件容易做漏的事：
 * <ol>
 *   <li><b>不能只用角色门代替</b>：admin 但没做二次验证 → 40302（不是放行、也不是 40301）；</li>
 *   <li><b>不能只看"有没有记录"</b>：必须绑定当前 {@code jti}——换了 token 就得重新验证；</li>
 *   <li><b>不能忽略有效期</b>：过期会话等同不存在；</li>
 *   <li><b>不能颠倒判定顺序</b>：非 admin 必须先得到 40301，而不是被 step-up 拦成 40302
 *       （否则会把"你不是管理员"误报成"请再验证一次"）。</li>
 * </ol>
 *
 * <p>直接调用 {@code preHandle}，SecurityContext 手工装配——不加载 Spring、不连库。
 */
class AdminStepUpInterceptorTest {

    private static final long ADMIN_ID = 119L;
    private static final String JTI_CURRENT = "jti-current";
    private static final String JTI_OTHER = "jti-other";

    private AuthProperties properties;
    private StubStepUpMapper stepUpMapper;
    private StubUserMapper userMapper;
    private AdminStepUpInterceptor interceptor;

    @BeforeEach
    void setUp() {
        properties = TestGuards.auth();
        properties.getAdminStepUp().setRequired(true);
        stepUpMapper = new StubStepUpMapper();
        userMapper = new StubUserMapper();
        userMapper.roles = List.of("admin", "customer");
        interceptor = new AdminStepUpInterceptor(
                stepUpMapper, userMapper, new StubAccountStatusStore(true), properties);
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    @Test
    @DisplayName("① 未认证 → 401/40101")
    void anonymousIsRejected() {
        BizException e = assertThrows(BizException.class,
                () -> interceptor.preHandle(request(), null, null));

        assertEquals(ErrorCode.UNAUTHORIZED, e.getErrorCode());
    }

    @Test
    @DisplayName("② 已登录但非 admin → 403/40301（不是 40302）")
    void nonAdminGetsForbiddenNotStepUp() {
        authenticate("1001", List.of("customer"), JTI_CURRENT);

        BizException e = assertThrows(BizException.class,
                () -> interceptor.preHandle(request(), null, null));

        assertEquals(ErrorCode.FORBIDDEN, e.getErrorCode());
        assertEquals(40301, e.getErrorCode().code());
    }

    @Test
    @DisplayName("③ admin 但账号被禁用 → 401/40105")
    void disabledAccountIsRejected() {
        interceptor = new AdminStepUpInterceptor(
                stepUpMapper, userMapper, new StubAccountStatusStore(false), properties);
        authenticate(String.valueOf(ADMIN_ID), List.of("admin"), JTI_CURRENT);

        BizException e = assertThrows(BizException.class,
                () -> interceptor.preHandle(request(), null, null));

        assertEquals(ErrorCode.ACCOUNT_DISABLED, e.getErrorCode());
    }

    @Test
    @DisplayName("④ token 说 admin 但库里角色已撤 → 403/40301")
    void revokedRoleIsRejected() {
        authenticate(String.valueOf(ADMIN_ID), List.of("admin"), JTI_CURRENT);
        userMapper.roles = List.of("customer");

        BizException e = assertThrows(BizException.class,
                () -> interceptor.preHandle(request(), null, null));

        assertEquals(ErrorCode.FORBIDDEN, e.getErrorCode());
    }

    @Test
    @DisplayName("⑤ admin 未做 step-up → 403/40302（artisan 授予路径同样拦）")
    void adminWithoutStepUpIsRejectedOnArtisanGrant() {
        authenticate(String.valueOf(ADMIN_ID), List.of("admin"), JTI_CURRENT);

        BizException e = assertThrows(BizException.class,
                () -> interceptor.preHandle(request("/api/v1/auth/artisan/grant"), null, null));

        assertEquals(ErrorCode.STEP_UP_REQUIRED, e.getErrorCode());
    }

    @Test
    @DisplayName("⑤-b admin 未做 step-up → 403/40302（artisan 撤销路径同样拦）")
    void adminWithoutStepUpIsRejectedOnArtisanRevoke() {
        authenticate(String.valueOf(ADMIN_ID), List.of("admin"), JTI_CURRENT);

        BizException e = assertThrows(BizException.class,
                () -> interceptor.preHandle(request("/api/v1/auth/artisan/revoke"), null, null));

        assertEquals(ErrorCode.STEP_UP_REQUIRED, e.getErrorCode());
    }

    @Test
    @DisplayName("⑥ admin 且当前 jti 有有效会话 → 放行")
    void adminWithValidSessionPasses() {
        authenticate(String.valueOf(ADMIN_ID), List.of("admin"), JTI_CURRENT);
        stepUpMapper.put(ADMIN_ID, JTI_CURRENT, LocalDateTime.now().plusMinutes(10), null);

        assertTrue(interceptor.preHandle(request(), null, null));
    }

    @Test
    @DisplayName("⑦ 跨 Token：会话绑定 jti-A，换 token（jti-B）后必须重新验证")
    void stepUpIsBoundToJti() {
        stepUpMapper.put(ADMIN_ID, JTI_OTHER, LocalDateTime.now().plusMinutes(10), null);
        authenticate(String.valueOf(ADMIN_ID), List.of("admin"), JTI_CURRENT);

        BizException e = assertThrows(BizException.class,
                () -> interceptor.preHandle(request(), null, null));

        assertEquals(ErrorCode.STEP_UP_REQUIRED, e.getErrorCode());
    }

    @Test
    @DisplayName("⑧ 会话已过期 → 403/40302")
    void expiredSessionIsRejected() {
        authenticate(String.valueOf(ADMIN_ID), List.of("admin"), JTI_CURRENT);
        stepUpMapper.put(ADMIN_ID, JTI_CURRENT, LocalDateTime.now().minusSeconds(1), null);

        BizException e = assertThrows(BizException.class,
                () -> interceptor.preHandle(request(), null, null));

        assertEquals(ErrorCode.STEP_UP_REQUIRED, e.getErrorCode());
    }

    @Test
    @DisplayName("⑨ 会话已撤销 → 403/40302")
    void revokedSessionIsRejected() {
        authenticate(String.valueOf(ADMIN_ID), List.of("admin"), JTI_CURRENT);
        stepUpMapper.put(ADMIN_ID, JTI_CURRENT, LocalDateTime.now().plusMinutes(10), LocalDateTime.now());

        BizException e = assertThrows(BizException.class,
                () -> interceptor.preHandle(request(), null, null));

        assertEquals(ErrorCode.STEP_UP_REQUIRED, e.getErrorCode());
    }

    @Test
    @DisplayName("⑩ dev 关闭强制（required=false）→ 放行，但角色门仍在")
    void requiredFalseStillEnforcesRole() {
        properties.getAdminStepUp().setRequired(false);
        authenticate(String.valueOf(ADMIN_ID), List.of("admin"), JTI_CURRENT);

        assertTrue(interceptor.preHandle(request(), null, null));

        authenticate("1002", List.of("customer"), JTI_CURRENT);
        assertEquals(ErrorCode.FORBIDDEN, assertThrows(BizException.class,
                () -> interceptor.preHandle(request(), null, null)).getErrorCode());
    }

    /* ---------------- 夹具 ---------------- */

    private static MockHttpServletRequest request() {
        return request("/api/v1/admin/accounts/1/status");
    }

    private static MockHttpServletRequest request(String uri) {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", uri);
        request.setRequestURI(uri);
        return request;
    }

    private static void authenticate(String subject, List<String> roles, String jti) {
        Jwt jwt = Jwt.withTokenValue("token-for-test")
                .header("alg", "HS256")
                .subject(subject)
                .claim("rol", roles)
                .claim("jti", jti)
                .issuedAt(Instant.now().minusSeconds(60))
                .expiresAt(Instant.now().plusSeconds(3600))
                .build();
        List<SimpleGrantedAuthority> authorities = roles.stream()
                .map(r -> new SimpleGrantedAuthority("ROLE_" + r.toUpperCase()))
                .toList();
        JwtAuthenticationToken authentication = new JwtAuthenticationToken(jwt, authorities, subject);
        SecurityContextHolder.getContext().setAuthentication(authentication);
    }

    private static class StubStepUpMapper implements AdminStepUpMapper {
        private final Map<String, AdminStepUpRow> rows = new LinkedHashMap<>();

        void put(long userId, String jti, LocalDateTime expiresAt, LocalDateTime revokedAt) {
            AdminStepUpRow row = new AdminStepUpRow();
            row.setUserId(userId);
            row.setJti(jti);
            row.setExpiresAt(expiresAt);
            row.setRevokedAt(revokedAt);
            rows.put(userId + ":" + jti, row);
        }

        @Override
        public int insert(AdminStepUpRow row) {
            put(row.getUserId(), row.getJti(), row.getExpiresAt(), null);
            return 1;
        }

        @Override
        public AdminStepUpRow selectValid(long userId, String jti) {
            AdminStepUpRow row = rows.get(userId + ":" + jti);
            if (row == null || row.getRevokedAt() != null) {
                return null;
            }
            return row.getExpiresAt() != null && row.getExpiresAt().isAfter(LocalDateTime.now()) ? row : null;
        }

        @Override
        public int revokeByUserAndJti(long userId, String jti, String reason) {
            AdminStepUpRow row = rows.get(userId + ":" + jti);
            if (row == null) {
                return 0;
            }
            row.setRevokedAt(LocalDateTime.now());
            return 1;
        }

        @Override
        public int revokeAllByUser(long userId, String reason) {
            return 0;
        }
    }

    private static class StubUserMapper implements AuthUserMapper {
        List<String> roles = List.of();

        @Override
        public IdentityAccountRow selectByPhoneHash(String hash) {
            return null;
        }

        @Override
        public IdentityAccountRow selectByUserId(long userId) {
            return null;
        }

        @Override
        public Long selectIdByUserNo(String userNo) {
            return null;
        }

        @Override
        public List<String> selectRoles(long userId) {
            return roles;
        }

        @Override
        public ShopRow selectShopByOwner(long userId) {
            return null;
        }

        @Override
        public ProfileRow selectProfile(long userId) {
            return null;
        }

        @Override
        public int insertAccount(AccountInsert row) {
            return 0;
        }

        @Override
        public int insertIdentity(long userId, String provider, String hash, byte[] encrypted) {
            return 0;
        }

        @Override
        public int insertRole(long userId, String roleCode) {
            return 0;
        }

        @Override
        public int insertRoleWithGrant(long userId, String roleCode, long grantedBy) {
            return 0;
        }

        @Override
        public int deleteRole(long userId, String roleCode) {
            return 0;
        }

        @Override
        public int insertProfile(long userId) {
            return 0;
        }

        @Override
        public int insertPrivacySetting(long userId) {
            return 0;
        }

        @Override
        public int updateLastLogin(long userId) {
            return 0;
        }
    }

    /** 账号状态缓存：直接给定结论，避免为了一个布尔拉起整条 DB 链路。 */
    private static class StubAccountStatusStore extends AccountStatusStore {
        private final boolean active;

        StubAccountStatusStore(boolean active) {
            super(new UserAccountStatusMapper() {
                @Override
                public AccountStatusRow selectStatus(long userId) {
                    return null;
                }
            }, new AuthProperties());
            this.active = active;
        }

        @Override
        public boolean isActive(long userId) {
            return active;
        }
    }
}
