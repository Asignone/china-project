package com.zhichi.zhichibackend.common.auth;

import com.zhichi.zhichibackend.module.auth.mapper.RevokedTokenMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * {@link RevokedTokenChecker} 单测（W6-0.2 / 方案 C1）。
 *
 * <p>这条链路的风险不在"能不能查"，而在<b>三态不能被压成布尔</b>：
 * 把 UNAVAILABLE 当成"未吊销"= 放行已吊销 token；当成"已吊销"= 把服务故障伪装成凭证失效。
 * 因此这里逐个断言三种返回，外加"缺 jti"的边界。
 *
 * <p>不加载 Spring、不连库：Mapper 用匿名实现替身。
 */
class RevokedTokenCheckerTest {

    private static StubMapper mapper() {
        return new StubMapper();
    }

    @Test
    @DisplayName("① 黑名单无记录 → NOT_REVOKED（存量 token 兼容）")
    void notRevoked() {
        StubMapper mapper = mapper();
        mapper.hits = 0;

        RevokedTokenChecker checker = new RevokedTokenChecker(mapper);

        assertEquals(RevokedTokenChecker.Result.NOT_REVOKED, checker.check("jti-1"));
        assertEquals(1, mapper.calls, "应当恰好查询一次");
    }

    @Test
    @DisplayName("② 命中记录 → REVOKED")
    void revoked() {
        StubMapper mapper = mapper();
        mapper.hits = 1;

        RevokedTokenChecker checker = new RevokedTokenChecker(mapper);

        assertEquals(RevokedTokenChecker.Result.REVOKED, checker.check("jti-1"));
    }

    @Test
    @DisplayName("③ 查询抛异常 → UNAVAILABLE（不是 NOT_REVOKED，也不是 REVOKED）")
    void unavailableOnFailure() {
        StubMapper mapper = mapper();
        mapper.error = new IllegalStateException("db down");

        RevokedTokenChecker checker = new RevokedTokenChecker(mapper);

        assertEquals(RevokedTokenChecker.Result.UNAVAILABLE, checker.check("jti-1"));
    }

    @Test
    @DisplayName("④ jti 缺失/空白 → REVOKED，且不查库")
    void missingJtiIsTreatedAsUnusable() {
        StubMapper mapper = mapper();

        RevokedTokenChecker checker = new RevokedTokenChecker(mapper);

        assertEquals(RevokedTokenChecker.Result.REVOKED, checker.check(null));
        assertEquals(RevokedTokenChecker.Result.REVOKED, checker.check("   "));
        assertEquals(0, mapper.calls, "无 jti 时不应产生数据库查询");
    }

    /** 替身：可控命中数与异常。 */
    private static class StubMapper implements RevokedTokenMapper {

        private int hits;
        private RuntimeException error;
        private int calls;

        @Override
        public int insert(RevokedTokenRow row) {
            return 1;
        }

        @Override
        public int countByJti(String jti) {
            calls++;
            if (error != null) {
                throw error;
            }
            return hits;
        }
    }
}
