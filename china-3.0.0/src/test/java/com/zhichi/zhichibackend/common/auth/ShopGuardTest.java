package com.zhichi.zhichibackend.common.auth;

import com.zhichi.zhichibackend.common.exception.BizException;
import com.zhichi.zhichibackend.common.exception.ErrorCode;
import com.zhichi.zhichibackend.module.shop.mapper.ShopMemberMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@link ShopGuard} 单测（T0-1，8 条）。
 *
 * <p>用手写桩实现 {@link Identity} 与 {@link ShopMemberMapper}，<b>不引入 Mockito</b>
 * （V4 §3.3：未确认 Mockito 已带入依赖前，不加依赖）。
 *
 * <p>被测账号固定为 userId=118 / userNo=T100002 / 角色 artisan。
 */
class ShopGuardTest {

    private static final long ME = 118L;

    private final StubIdentity identity = new StubIdentity();
    private final StubMapper mapper = new StubMapper();
    private final ShopGuard guard = new ShopGuard(identity, mapper);

    @Test
    @DisplayName("① owner 通过 requireOwner")
    void ownerPassesRequireOwner() {
        mapper.membership(19L, "owner", "active", "active", null);
        guard.requireOwner(19L); // 不抛即通过
        guard.requireMember(19L);
    }

    @Test
    @DisplayName("② staff 通过 requireMember")
    void staffPassesRequireMember() {
        mapper.membership(19L, "staff", "active", "active", null);
        guard.requireMember(19L);
    }

    @Test
    @DisplayName("③ staff 被 requireOwner 拒 → 404")
    void staffFailsRequireOwner() {
        mapper.membership(19L, "staff", "active", "active", null);
        assertNotFound(() -> guard.requireOwner(19L));
    }

    @Test
    @DisplayName("④ 非成员 → 404")
    void nonMemberIsNotFound() {
        // 不插入任何成员关系
        assertNotFound(() -> guard.requireMember(19L));
        assertNotFound(() -> guard.requireOwner(19L));
    }

    @Test
    @DisplayName("⑤ 店铺 suspended → 404（成员记录仍 active）")
    void suspendedShopIsNotFound() {
        mapper.membership(19L, "owner", "active", "suspended", null);
        assertNotFound(() -> guard.requireMember(19L));
        assertNotFound(() -> guard.requireOwner(19L));
    }

    @Test
    @DisplayName("⑥ 作品软删 / 非自家 → 404")
    void productOwnershipFails() {
        // 作品不存在（软删在 SQL 层已过滤为 null）
        assertNotFound(() -> guard.requireProductOwner(1023L));

        // 作品存在但属于别家店铺（id=1），而当前用户不是该店成员
        mapper.product(1001L, 1L);
        mapper.membership(1L, null, null, "active", null);
        assertNotFound(() -> guard.requireProductOwner(1001L));

        // 自家作品：通过并返回 shopId
        mapper.product(1023L, 19L);
        mapper.membership(19L, "owner", "active", "active", null);
        assertEquals(19L, guard.requireProductOwner(1023L));
    }

    @Test
    @DisplayName("⑦ myShopIds 空集合不抛")
    void myShopIdsEmptyIsAllowed() {
        assertTrue(guard.myShopIds().isEmpty());
        assertEquals(0, guard.myShopIds().size());
    }

    @Test
    @DisplayName("⑧ 多店是合法状态：myShopIds 返回全部，不再有『替我选一家』的方法")
    void multiShopIsLegitimate() {
        // 无店：空集合（未开店是合法状态，不抛）
        assertTrue(guard.myShopIds().isEmpty());

        // 多店（U-10 裁决 2026-11-13）：一人多店是正常业务模型，不再抛数据异常。
        // 原断言"多店 → ShopDataAnomalyException（500）"随单店假设一并废止；
        // 该断言保护的真正目标是"绝不自动选取第一家"，现在由 API 层承担：
        // ShopGuard 不再提供 findMyShopId/myOnlyShopId，调用方必须持有显式 shopId。
        mapper.shopIds.addAll(List.of(19L, 20L));
        assertEquals(Set.of(19L, 20L), guard.myShopIds());

        // 显式 shopId 仍然逐个校验：是成员才通过，不是成员一律 404
        mapper.membership(19L, "owner", "active", "active", null);
        guard.requireMember(19L);
        assertEquals("owner", guard.requireMemberRole(19L));
        assertNotFound(() -> guard.requireMember(20L));
    }

    private static void assertNotFound(org.junit.jupiter.api.function.Executable executable) {
        BizException e = assertThrows(BizException.class, executable);
        assertEquals(ErrorCode.NOT_FOUND, e.getErrorCode());
    }

    /* ---------------- 桩 ---------------- */

    private static class StubIdentity implements Identity {
        @Override
        public long id() {
            return ME;
        }

        @Override
        public String userNo() {
            return "T100002";
        }

        @Override
        public List<String> roles() {
            return List.of("artisan", "customer");
        }

        @Override
        public boolean hasRole(String role) {
            return "artisan".equalsIgnoreCase(role) || "customer".equalsIgnoreCase(role);
        }

        @Override
        public String jti() {
            return "jti-stub";
        }
    }

    private static class StubMapper implements ShopMemberMapper {

        private final Map<Long, MemberRow> memberships = new HashMap<>();
        private final Map<Long, Long> productShop = new HashMap<>();
        final List<Long> shopIds = new ArrayList<>();

        void membership(long shopId, String memberRole, String memberStatus, String shopStatus, LocalDateTime deletedAt) {
            MemberRow row = new MemberRow();
            row.setMemberRole(memberRole);
            row.setMemberStatus(memberStatus);
            row.setShopStatus(shopStatus);
            row.setShopDeletedAt(deletedAt);
            memberships.put(shopId, row);
        }

        void product(long productId, long shopId) {
            productShop.put(productId, shopId);
        }

        @Override
        public List<Long> selectShopIdsByUserId(long userId) {
            return new ArrayList<>(shopIds);
        }

        @Override
        public MemberRow selectMembership(long shopId, long userId) {
            return memberships.get(shopId);
        }

        @Override
        public Long selectProductShopId(long productId) {
            return productShop.get(productId);
        }

        @Override
        public int insertOwner(long shopId, long userId) {
            return 1;
        }
    }
}
