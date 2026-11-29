package com.zhichi.zhichibackend.module.coupon.service;

import com.zhichi.zhichibackend.common.audit.AdminAuditMapper;
import com.zhichi.zhichibackend.common.audit.AdminOperationLogger;
import com.zhichi.zhichibackend.common.auth.Identity;
import com.zhichi.zhichibackend.common.auth.ShopGuard;
import com.zhichi.zhichibackend.common.exception.BizException;
import com.zhichi.zhichibackend.common.exception.ErrorCode;
import com.zhichi.zhichibackend.module.shop.mapper.ShopMemberMapper;
import com.zhichi.zhichibackend.module.coupon.mapper.CouponMapper;
import com.zhichi.zhichibackend.module.coupon.vo.ShopCouponScopeVO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 店铺券适用范围写入规则（W6-3）。
 *
 * <p>覆盖三条越权/越界路径：
 * <ol>
 *   <li>非本店成员设置范围 → <b>404</b>（不是 403，不确认店铺存在）；</li>
 *   <li>模板不存在 → 400；模板已下架 → 409（下架的券不允许新增接受设置）；</li>
 *   <li>整单覆盖：第二次提交的范围集合完全替换第一次，不留残行。</li>
 * </ol>
 */
class CouponScopeServiceTest {

    private static final long SHOP_ID = 11L;
    private static final String SHOP_NO = "S000011";
    private static final long TEMPLATE_ID = 1L;

    private FakeCouponMapper couponMapper;
    private FakeMemberMapper memberMapper;
    private FakeAuditMapper auditMapper;
    private CouponScopeService service;

    private boolean member = true;

    @BeforeEach
    void setUp() {
        couponMapper = new FakeCouponMapper();
        memberMapper = new FakeMemberMapper(() -> member);
        auditMapper = new FakeAuditMapper();
        Identity identity = new Identity() {
            @Override
            public long id() {
                return 700L;
            }

            @Override
            public String userNo() {
                return "T100002";
            }

            @Override
            public List<String> roles() {
                return List.of("artisan");
            }

            @Override
            public boolean hasRole(String role) {
                return "artisan".equalsIgnoreCase(role);
            }

            @Override
            public String jti() {
                return "jti-artisan";
            }
        };
        service = new CouponScopeService(couponMapper, new ShopGuard(identity, memberMapper),
                new AdminOperationLogger(auditMapper, identity));
    }

    @Test
    @DisplayName("成员设置：upsert 策略 + 整单覆盖范围 + 1 条 required 审计")
    void memberCanSetScope() {
        ShopCouponScopeVO vo = service.setScope(SHOP_NO, String.valueOf(TEMPLATE_ID), Map.of(
                "accepted", true,
                "minThreshold", 199,
                "note", "本店可用",
                "scopes", List.of(Map.of("scopeType", "craft", "scopeRefId", 22))));

        assertThat(vo.getAccepted()).isTrue();
        assertThat(vo.getMinThreshold()).isEqualByComparingTo("199");
        assertThat(vo.getScopes()).hasSize(1);
        assertThat(auditMapper.rows).hasSize(1);
        assertThat(auditMapper.rows.get(0).getAction()).isEqualTo("coupon.scope.update");

        // 整单覆盖：第二次提交后只剩本次的范围
        ShopCouponScopeVO second = service.setScope(SHOP_NO, String.valueOf(TEMPLATE_ID), Map.of(
                "accepted", false,
                "scopes", List.of(Map.of("scopeType", "product", "scopeRefId", 1001))));
        assertThat(second.getAccepted()).isFalse();
        assertThat(second.getScopes()).hasSize(1);
        assertThat(second.getScopes().get(0).getScopeType()).isEqualTo("product");
    }

    @Test
    @DisplayName("非本店成员：404（不泄露店铺是否存在）")
    void strangerGets404() {
        member = false;
        assertThatThrownBy(() -> service.setScope(SHOP_NO, String.valueOf(TEMPLATE_ID),
                Map.of("accepted", true)))
                .isInstanceOf(BizException.class)
                .extracting(e -> ((BizException) e).getErrorCode())
                .isEqualTo(ErrorCode.NOT_FOUND);
    }

    @Test
    @DisplayName("模板不存在 → 400；模板已下架 → 409")
    void templateChecks() {
        assertThatThrownBy(() -> service.setScope(SHOP_NO, "999999", Map.of("accepted", true)))
                .isInstanceOf(BizException.class)
                .extracting(e -> ((BizException) e).getErrorCode())
                .isEqualTo(ErrorCode.INVALID_PARAM);

        couponMapper.template.setEnabled(false);
        assertThatThrownBy(() -> service.setScope(SHOP_NO, String.valueOf(TEMPLATE_ID),
                Map.of("accepted", true)))
                .isInstanceOf(BizException.class)
                .extracting(e -> ((BizException) e).getErrorCode())
                .isEqualTo(ErrorCode.CONFLICT);
    }

    @Test
    @DisplayName("未设置过的店铺：读回默认值（accepted=false / 0 门槛 / 空范围），不 404")
    void readReturnsDefaultsWhenUnset() {
        ShopCouponScopeVO vo = service.read(SHOP_ID, 12345L);
        assertThat(vo.getAccepted()).isFalse();
        assertThat(vo.getMinThreshold()).isEqualByComparingTo("0");
        assertThat(vo.getScopes()).isEmpty();
    }

    @Test
    @DisplayName("非法入参：accepted 非布尔 / 范围类型非法 / 重复项 → 400")
    void invalidBody() {
        assertThatThrownBy(() -> service.setScope(SHOP_NO, String.valueOf(TEMPLATE_ID),
                Map.of("accepted", "yes")))
                .isInstanceOf(BizException.class)
                .extracting(e -> ((BizException) e).getErrorCode())
                .isEqualTo(ErrorCode.INVALID_PARAM);

        assertThatThrownBy(() -> service.setScope(SHOP_NO, String.valueOf(TEMPLATE_ID),
                Map.of("scopes", List.of(Map.of("scopeType", "unknown", "scopeRefId", 1)))))
                .isInstanceOf(BizException.class)
                .extracting(e -> ((BizException) e).getErrorCode())
                .isEqualTo(ErrorCode.INVALID_PARAM);

        assertThatThrownBy(() -> service.setScope(SHOP_NO, String.valueOf(TEMPLATE_ID),
                Map.of("scopes", List.of(
                        Map.of("scopeType", "craft", "scopeRefId", 1),
                        Map.of("scopeType", "craft", "scopeRefId", 1)))))
                .isInstanceOf(BizException.class)
                .extracting(e -> ((BizException) e).getErrorCode())
                .isEqualTo(ErrorCode.INVALID_PARAM);
    }

    /* ============================================================ 内存实现 */

    static class FakeMemberMapper implements ShopMemberMapper {

        private final java.util.function.BooleanSupplier isMember;

        FakeMemberMapper(java.util.function.BooleanSupplier isMember) {
            this.isMember = isMember;
        }

        @Override
        public List<Long> selectShopIdsByUserId(long userId) {
            return isMember.getAsBoolean() ? List.of(SHOP_ID) : List.of();
        }

        @Override
        public MemberRow selectMembership(long shopId, long userId) {
            if (!isMember.getAsBoolean() || shopId != SHOP_ID) {
                return null;
            }
            MemberRow row = new MemberRow();
            row.setMemberRole("owner");
            row.setMemberStatus("active");
            row.setShopStatus("active");
            return row;
        }

        @Override
        public Long selectProductShopId(long productId) {
            return SHOP_ID;
        }

        @Override
        public int insertOwner(long shopId, long userId) {
            return 1;
        }
    }

    static class FakeCouponMapper implements CouponMapper {
        final CouponMapper.TemplateRow template = new CouponMapper.TemplateRow();
        final List<PolicyRow> policies = new ArrayList<>();
        final List<ScopeRow> policyScopes = new ArrayList<>();
        private long seq = 1;

        FakeCouponMapper() {
            template.setId(TEMPLATE_ID);
            template.setCouponCode("CP20261116000001");
            template.setEnabled(true);
            template.setClaimedCount(0);
            template.setPerUserLimit(1);
        }

        @Override
        public TemplateRow selectTemplate(long id) {
            return id == TEMPLATE_ID ? template : null;
        }

        @Override
        public TemplateRow selectTemplateForUpdate(long id) {
            return selectTemplate(id);
        }

        @Override
        public Long selectIdByCode(String couponCode) {
            return null;
        }

        @Override
        public int insertTemplate(TemplateRow row) {
            return 1;
        }

        @Override
        public int updateTemplate(TemplateRow row) {
            return 1;
        }

        @Override
        public int updateEnabled(long id, boolean enabled) {
            return 1;
        }

        @Override
        public int deleteTemplate(long id) {
            return 1;
        }

        @Override
        public int incrementClaimed(long id) {
            return 1;
        }

        @Override
        public List<ScopeRow> selectScopes(long templateId) {
            return List.of();
        }

        @Override
        public int deleteScopes(long templateId) {
            return 0;
        }

        @Override
        public int insertScope(long templateId, String scopeType, long scopeRefId) {
            return 1;
        }

        @Override
        public int countUserCoupons(long userId, long templateId) {
            return 0;
        }

        @Override
        public int insertUserCoupon(UserCouponRow row) {
            return 1;
        }

        @Override
        public Long selectUserCouponIdByNo(String couponNo) {
            return null;
        }

        @Override
        public UserCouponRow selectUserCoupon(long id) {
            return null;
        }

        @Override
        public Long selectShopIdByNo(String shopNo) {
            return SHOP_NO.equals(shopNo) ? SHOP_ID : null;
        }

        @Override
        public PolicyRow selectPolicy(long shopId, long templateId) {
            return policies.stream()
                    .filter(p -> p.getShopId() == shopId && p.getCouponTemplateId() == templateId)
                    .findFirst().orElse(null);
        }

        @Override
        public int upsertPolicy(long shopId, long templateId, boolean accepted,
                                BigDecimal minThreshold, String note) {
            PolicyRow row = selectPolicy(shopId, templateId);
            if (row == null) {
                row = new PolicyRow();
                row.setId(seq++);
                row.setShopId(shopId);
                row.setCouponTemplateId(templateId);
                policies.add(row);
            }
            row.setAccepted(accepted);
            row.setMinThreshold(minThreshold);
            row.setNote(note);
            row.setUpdatedAt(LocalDateTime.now());
            return 1;
        }

        @Override
        public List<ScopeRow> selectPolicyScopes(long policyId) {
            return List.copyOf(policyScopes);
        }

        @Override
        public int deletePolicyScopes(long policyId) {
            int before = policyScopes.size();
            policyScopes.clear();
            return before;
        }

        @Override
        public int insertPolicyScope(long policyId, String scopeType, long scopeRefId) {
            ScopeRow row = new ScopeRow();
            row.setId(seq++);
            row.setScopeType(scopeType);
            row.setScopeRefId(scopeRefId);
            policyScopes.add(row);
            return 1;
        }

        /* ---------------- 读侧（P0-1） ---------------- */

        @Override
        public List<TemplateRow> selectTemplates(Long userId, boolean onlyAvailable) {
            return List.of(template);
        }

        @Override
        public List<UserCouponDetailRow> selectUserCoupons(long userId) {
            return List.of();
        }

        @Override
        public List<PolicyRow> selectPoliciesByShop(long shopId) {
            return policies.stream().filter(p -> p.getShopId() == shopId).toList();
        }

        @Override
        public List<ScopeRow> selectScopesByTemplateIds(List<Long> templateIds) {
            return List.of();
        }

        @Override
        public List<ScopeRow> selectPolicyScopesByPolicyIds(List<Long> policyIds) {
            return List.copyOf(policyScopes);
        }
    }

    static class FakeAuditMapper implements AdminAuditMapper {
        final List<AuditRow> rows = new ArrayList<>();

        @Override
        public int insert(AuditRow row) {
            rows.add(row);
            return 1;
        }
    }
}
