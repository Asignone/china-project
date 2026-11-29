package com.zhichi.zhichibackend.module.auth.service;

import com.zhichi.zhichibackend.common.audit.AdminAuditMapper;
import com.zhichi.zhichibackend.common.audit.AdminOperationLogger;
import com.zhichi.zhichibackend.common.auth.AccountStatusStore;
import com.zhichi.zhichibackend.common.auth.Identity;
import com.zhichi.zhichibackend.common.exception.BizException;
import com.zhichi.zhichibackend.common.exception.ErrorCode;
import com.zhichi.zhichibackend.config.AuthProperties;
import com.zhichi.zhichibackend.module.auth.mapper.AdminStepUpMapper;
import com.zhichi.zhichibackend.module.auth.mapper.AuthUserMapper;
import com.zhichi.zhichibackend.module.auth.vo.ArtisanRoleVO;
import com.zhichi.zhichibackend.module.shop.mapper.ShopMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * {@link ArtisanRoleService} 单测（P3 · 匠人审核 / L2）。
 *
 * <p>覆盖五类边界：
 * <ol>
 *   <li><b>幂等</b>：重复授予/重复撤销不写库、不重复审计，{@code changed=false}；</li>
 *   <li><b>不可授予无效账号</b>：禁用/注销账号授予等于制造假权限；</li>
 *   <li><b>撤销前必须无店</b>：否则店铺会变成无人可管（安全默认值，登记待决策）；</li>
 *   <li><b>留痕必写</b>：{@code artisan.grant}/{@code artisan.revoke} 走 logRequired，失败即回滚；</li>
 *   <li><b>撤销连带失效</b>：step-up 会话按 {@code role_revoked} 全量撤销。</li>
 * </ol>
 */
class ArtisanRoleServiceTest {

    private static final long ADMIN_ID = 119L;
    private static final long TARGET_ID = 117L;

    private static final Identity ADMIN = new Identity() {
        @Override
        public long id() {
            return ADMIN_ID;
        }

        @Override
        public String userNo() {
            return "T100003";
        }

        @Override
        public List<String> roles() {
            return List.of("admin");
        }

        @Override
        public boolean hasRole(String role) {
            return "admin".equals(role);
        }

        @Override
        public String jti() {
            return "admin-jti";
        }
    };

    private StubAuthUserMapper authMapper;
    private StubShopMapper shopMapper;
    private StubStepUpMapper stepUpMapper;
    private StubAuditMapper auditMapper;
    private ArtisanRoleService service;

    @BeforeEach
    void setUp() {
        authMapper = new StubAuthUserMapper();
        shopMapper = new StubShopMapper();
        stepUpMapper = new StubStepUpMapper();
        auditMapper = new StubAuditMapper();
        service = new ArtisanRoleService(
                authMapper,
                shopMapper,
                stepUpMapper,
                new AdminOperationLogger(auditMapper, ADMIN),
                new AccountStatusStore(null, new AuthProperties()),
                ADMIN);
    }

    @Test
    @DisplayName("授予：写 user_role（带 granted_by）+ artisan.grant 审计")
    void grantWritesRoleAndAudit() {
        authMapper.account = account("active", null);

        ArtisanRoleVO vo = service.grant(TARGET_ID, null);

        assertThat(vo.getArtisan()).isTrue();
        assertThat(vo.getChanged()).isTrue();
        assertThat(authMapper.grantCalls).isEqualTo(1);
        assertThat(authMapper.lastGrantedBy).isEqualTo(ADMIN_ID);
        assertThat(authMapper.lastRole).isEqualTo("artisan");
        assertThat(auditMapper.rows).hasSize(1);
        assertThat(auditMapper.rows.get(0).getAction()).isEqualTo("artisan.grant");
        assertThat(auditMapper.rows.get(0).getTargetType()).isEqualTo("user_role");
        assertThat(auditMapper.rows.get(0).getAfterJson()).contains("artisan");
    }

    @Test
    @DisplayName("授予幂等：已是匠人 → changed=false，不写库、不重复审计")
    void grantIsIdempotent() {
        authMapper.account = account("active", null);
        authMapper.roles = List.of("artisan", "customer");

        ArtisanRoleVO vo = service.grant(TARGET_ID, null);

        assertThat(vo.getChanged()).isFalse();
        assertThat(vo.getArtisan()).isTrue();
        assertThat(authMapper.grantCalls).isZero();
        assertThat(auditMapper.rows).isEmpty();
    }

    @Test
    @DisplayName("授予禁用账号：409，不写角色")
    void grantToDisabledAccountRejected() {
        authMapper.account = account("disabled", null);

        BizException e = assertThrows(BizException.class, () -> service.grant(TARGET_ID, null));

        assertThat(e.getErrorCode()).isEqualTo(ErrorCode.CONFLICT);
        assertThat(authMapper.grantCalls).isZero();
    }

    @Test
    @DisplayName("授予已注销账号：409，不写角色")
    void grantToDeletedAccountRejected() {
        authMapper.account = account("active", LocalDateTime.now());

        BizException e = assertThrows(BizException.class, () -> service.grant(TARGET_ID, null));

        assertThat(e.getErrorCode()).isEqualTo(ErrorCode.CONFLICT);
        assertThat(authMapper.grantCalls).isZero();
    }

    @Test
    @DisplayName("参数：user_id 与 user_no 都缺 → 400，且不查账号")
    void grantWithoutTargetRejected() {
        BizException e = assertThrows(BizException.class, () -> service.grant(null, "  "));

        assertThat(e.getErrorCode()).isEqualTo(ErrorCode.INVALID_PARAM);
        assertThat(authMapper.selectByUserIdCalls).isZero();
    }

    @Test
    @DisplayName("按 user_no 授予：反查主键成功后可正常授予")
    void grantByUserNo() {
        authMapper.account = account("active", null);
        authMapper.idByUserNo = TARGET_ID;

        ArtisanRoleVO vo = service.grant(null, "U100005");

        assertThat(vo.getChanged()).isTrue();
        assertThat(authMapper.grantCalls).isEqualTo(1);
        assertThat(authMapper.lastTargetId).isEqualTo(TARGET_ID);
    }

    @Test
    @DisplayName("按 user_no 授予：编号不存在 → 404")
    void grantByUnknownUserNo() {
        authMapper.idByUserNo = null;

        BizException e = assertThrows(BizException.class, () -> service.grant(null, "U999999"));

        assertThat(e.getErrorCode()).isEqualTo(ErrorCode.NOT_FOUND);
    }

    @Test
    @DisplayName("撤销：名下无店 → 删角色 + artisan.revoke 审计 + 撤销 step-up 会话")
    void revokeWritesRoleAuditAndStepUp() {
        authMapper.account = account("active", null);
        authMapper.roles = List.of("artisan", "customer");
        shopMapper.ownedShops = 0;

        ArtisanRoleVO vo = service.revoke(TARGET_ID, null);

        assertThat(vo.getChanged()).isTrue();
        assertThat(vo.getArtisan()).isFalse();
        assertThat(authMapper.deleteCalls).isEqualTo(1);
        assertThat(auditMapper.rows.get(0).getAction()).isEqualTo("artisan.revoke");
        assertThat(auditMapper.rows.get(0).getTargetId()).isEqualTo(String.valueOf(TARGET_ID));
        assertThat(stepUpMapper.revokeAllCalls).isEqualTo(1);
        assertThat(stepUpMapper.lastReason).isEqualTo("role_revoked");
    }

    @Test
    @DisplayName("撤撤销：名下仍有店铺 → 409，不删角色、不动 step-up")
    void revokeBlockedWhenShopsRemain() {
        authMapper.account = account("active", null);
        authMapper.roles = List.of("artisan");
        shopMapper.ownedShops = 2;

        BizException e = assertThrows(BizException.class, () -> service.revoke(TARGET_ID, null));

        assertThat(e.getErrorCode()).isEqualTo(ErrorCode.CONFLICT);
        assertThat(e.getMessage()).contains("2 家店铺");
        assertThat(authMapper.deleteCalls).isZero();
        assertThat(auditMapper.rows).isEmpty();
        assertThat(stepUpMapper.revokeAllCalls).isZero();
    }

    @Test
    @DisplayName("撤销幂等：本无 artisan → changed=false，不留痕")
    void revokeIsIdempotent() {
        authMapper.account = account("active", null);
        authMapper.roles = List.of("customer");

        ArtisanRoleVO vo = service.revoke(TARGET_ID, null);

        assertThat(vo.getChanged()).isFalse();
        assertThat(authMapper.deleteCalls).isZero();
        assertThat(auditMapper.rows).isEmpty();
        assertThat(stepUpMapper.revokeAllCalls).isZero();
    }

    /* ============================================================ */

    private static AuthUserMapper.IdentityAccountRow account(String status, LocalDateTime deletedAt) {
        AuthUserMapper.IdentityAccountRow row = new AuthUserMapper.IdentityAccountRow();
        row.setUserId(TARGET_ID);
        row.setUserNo("U100005");
        row.setNickname("匠人甲");
        row.setStatus(status);
        row.setDeletedAt(deletedAt);
        return row;
    }

    private static class StubAuthUserMapper implements AuthUserMapper {

        IdentityAccountRow account;
        Long idByUserNo;
        List<String> roles = new ArrayList<>();
        int grantCalls;
        int deleteCalls;
        int selectByUserIdCalls;
        long lastTargetId;
        String lastRole;
        long lastGrantedBy;

        @Override
        public IdentityAccountRow selectByUserId(long userId) {
            selectByUserIdCalls++;
            return account;
        }

        @Override
        public Long selectIdByUserNo(String userNo) {
            return idByUserNo;
        }

        @Override
        public List<String> selectRoles(long userId) {
            return roles;
        }

        @Override
        public int insertRoleWithGrant(long userId, String roleCode, long grantedBy) {
            grantCalls++;
            lastTargetId = userId;
            lastRole = roleCode;
            lastGrantedBy = grantedBy;
            List<String> next = new ArrayList<>(roles);
            next.add(roleCode);
            roles = next;
            return 1;
        }

        @Override
        public int deleteRole(long userId, String roleCode) {
            deleteCalls++;
            List<String> next = new ArrayList<>(roles);
            next.remove(roleCode);
            roles = next;
            return 1;
        }

        @Override
        public IdentityAccountRow selectByPhoneHash(String hash) {
            throw new UnsupportedOperationException();
        }

        @Override
        public ShopRow selectShopByOwner(long userId) {
            throw new UnsupportedOperationException();
        }

        @Override
        public ProfileRow selectProfile(long userId) {
            throw new UnsupportedOperationException();
        }

        @Override
        public int insertAccount(AccountInsert row) {
            throw new UnsupportedOperationException();
        }

        @Override
        public int insertIdentity(long userId, String provider, String hash, byte[] encrypted) {
            throw new UnsupportedOperationException();
        }

        @Override
        public int insertRole(long userId, String roleCode) {
            throw new UnsupportedOperationException();
        }

        @Override
        public int insertProfile(long userId) {
            throw new UnsupportedOperationException();
        }

        @Override
        public int insertPrivacySetting(long userId) {
            throw new UnsupportedOperationException();
        }

        @Override
        public int updateLastLogin(long userId) {
            throw new UnsupportedOperationException();
        }
    }

    private static class StubShopMapper implements ShopMapper {

        int ownedShops;

        @Override
        public int countOwnedShops(long userId) {
            return ownedShops;
        }

        @Override
        public List<ShopRow> selectList(String artisan) {
            throw new UnsupportedOperationException();
        }

        @Override
        public ShopRow selectByNo(String shopNo) {
            throw new UnsupportedOperationException();
        }

        @Override
        public ShopRow selectById(Long id) {
            throw new UnsupportedOperationException();
        }

        @Override
        public List<MediaRow> selectMedia(List<Long> shopIds) {
            throw new UnsupportedOperationException();
        }

        @Override
        public MyShopRow selectByIdForMember(long shopId, long userId) {
            throw new UnsupportedOperationException();
        }

        @Override
        public List<MyShopRow> selectMyShops(long userId) {
            throw new UnsupportedOperationException();
        }

        @Override
        public int insertWithNo(ShopInsertRow row) {
            throw new UnsupportedOperationException();
        }

        @Override
        public int updateShopNo(long id, String shopNo) {
            throw new UnsupportedOperationException();
        }
    }

    private static class StubStepUpMapper implements AdminStepUpMapper {

        int revokeAllCalls;
        String lastReason;

        @Override
        public int revokeAllByUser(long userId, String reason) {
            revokeAllCalls++;
            lastReason = reason;
            return 1;
        }

        @Override
        public int insert(AdminStepUpRow row) {
            throw new UnsupportedOperationException();
        }

        @Override
        public AdminStepUpRow selectValid(long userId, String jti) {
            throw new UnsupportedOperationException();
        }

        @Override
        public int revokeByUserAndJti(long userId, String jti, String reason) {
            throw new UnsupportedOperationException();
        }
    }

    private static class StubAuditMapper implements AdminAuditMapper {
        final List<AuditRow> rows = new ArrayList<>();

        @Override
        public int insert(AuditRow row) {
            rows.add(row);
            return 1;
        }
    }
}
