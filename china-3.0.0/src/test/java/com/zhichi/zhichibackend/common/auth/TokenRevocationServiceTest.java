package com.zhichi.zhichibackend.common.auth;

import com.zhichi.zhichibackend.common.exception.BizException;
import com.zhichi.zhichibackend.common.exception.ErrorCode;
import com.zhichi.zhichibackend.module.auth.mapper.RevokedTokenMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jwt.Jwt;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * {@link TokenRevocationService} 单测（W6-0.2 / 方案 C1）。
 *
 * <p>写入侧的三条硬约束：
 * <ol>
 *   <li>jti / userId / exp <b>只能来自已验签的凭证</b>，不能自己算 TTL；</li>
 *   <li>重复吊销必须幂等（Mapper 返回 0 也算成功）；</li>
 *   <li>写失败必须报错，<b>不能</b>静默返回成功——"登出成功但 token 还能用"是最坏的失败形态。</li>
 * </ol>
 */
class TokenRevocationServiceTest {

    private static final long USER_ID = 119L;
    private static final String JTI = "33333333-3333-3333-3333-333333333333";

    @Test
    @DisplayName("① 正常吊销：jti/userId/expiresAt 来自凭证，reason 落库")
    void writesRowFromCredential() {
        Instant exp = Instant.now().plusSeconds(7200);
        StubMapper mapper = new StubMapper();
        TokenRevocationService service = service(mapper, exp);

        service.revokeCurrentToken(TokenRevocationService.REASON_LOGOUT);

        assertEquals(1, mapper.insertCalls);
        assertEquals(JTI, mapper.last.getJti());
        assertEquals(USER_ID, mapper.last.getUserId());
        assertEquals(LocalDateTime.ofInstant(exp, ZoneId.systemDefault()), mapper.last.getExpiresAt());
        assertEquals("logout", mapper.last.getReason());
        assertNull(mapper.last.getRevokedBy(), "自助登出没有代吊销人");
    }

    @Test
    @DisplayName("② 重复吊销幂等：Mapper 返回 0（命中重复）不抛异常")
    void duplicateIsIdempotent() {
        StubMapper mapper = new StubMapper();
        mapper.insertResult = 0;
        TokenRevocationService service = service(mapper, Instant.now().plusSeconds(60));

        service.revokeCurrentToken(TokenRevocationService.REASON_LOGOUT);

        assertEquals(1, mapper.insertCalls, "仍应尝试写入，由数据库主键保证幂等");
    }

    @Test
    @DisplayName("③ 写入失败 → 500/50000，不静默成功")
    void writeFailureSurfacesAsServerError() {
        StubMapper mapper = new StubMapper();
        mapper.error = new IllegalStateException("db down");
        TokenRevocationService service = service(mapper, Instant.now().plusSeconds(60));

        BizException e = assertThrows(BizException.class,
                () -> service.revokeCurrentToken(TokenRevocationService.REASON_LOGOUT));

        assertEquals(ErrorCode.INTERNAL_ERROR, e.getErrorCode());
        assertEquals(50000, e.getErrorCode().code());
    }

    @Test
    @DisplayName("④ 凭证缺 exp → 40102，且不写库")
    void missingExpIsRejected() {
        StubMapper mapper = new StubMapper();
        TokenRevocationService service = service(mapper, null);

        BizException e = assertThrows(BizException.class,
                () -> service.revokeCurrentToken(TokenRevocationService.REASON_LOGOUT));

        assertEquals(ErrorCode.TOKEN_INVALID, e.getErrorCode());
        assertEquals(0, mapper.insertCalls);
    }

    @Test
    @DisplayName("⑤ reason 超长 → 40001，不静默截断")
    void tooLongReasonIsRejected() {
        StubMapper mapper = new StubMapper();
        TokenRevocationService service = service(mapper, Instant.now().plusSeconds(60));

        BizException e = assertThrows(BizException.class,
                () -> service.revokeCurrentToken("x".repeat(33)));

        assertEquals(ErrorCode.INVALID_PARAM, e.getErrorCode());
        assertEquals(0, mapper.insertCalls);
    }

    /* ---------------- 夹具 ---------------- */

    private static TokenRevocationService service(StubMapper mapper, Instant expiresAt) {
        return new TokenRevocationService(mapper, new StubIdentity(), new StubCurrentUser(expiresAt));
    }

    private static class StubIdentity implements Identity {
        @Override
        public long id() {
            return USER_ID;
        }

        @Override
        public String userNo() {
            return "T100003";
        }

        @Override
        public List<String> roles() {
            return List.of("admin", "customer");
        }

        @Override
        public boolean hasRole(String role) {
            return "admin".equalsIgnoreCase(role);
        }

        @Override
        public String jti() {
            return JTI;
        }
    }

    /** 只覆写 {@code rawJwt()}：生产实现从 SecurityContext 取，这里直接给一个构造好的 Jwt。 */
    private static class StubCurrentUser extends CurrentUser {

        private final Instant expiresAt;

        StubCurrentUser(Instant expiresAt) {
            this.expiresAt = expiresAt;
        }

        @Override
        Jwt rawJwt() {
            Jwt.Builder builder = Jwt.withTokenValue("stub-token")
                    .header("alg", "HS256")
                    .subject(String.valueOf(USER_ID))
                    .claim("jti", JTI);
            if (expiresAt != null) {
                builder.expiresAt(expiresAt);
            }
            return builder.build();
        }
    }

    private static class StubMapper implements RevokedTokenMapper {

        private int insertResult = 1;
        private RuntimeException error;
        private int insertCalls;
        private RevokedTokenRow last;

        @Override
        public int insert(RevokedTokenRow row) {
            insertCalls++;
            last = row;
            if (error != null) {
                throw error;
            }
            return insertResult;
        }

        @Override
        public int countByJti(String jti) {
            return 0;
        }
    }
}
