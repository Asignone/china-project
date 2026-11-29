package com.zhichi.zhichibackend.module.coupon.service;

import com.zhichi.zhichibackend.common.audit.AdminAuditMapper;
import com.zhichi.zhichibackend.common.audit.AdminOperationLogger;
import com.zhichi.zhichibackend.common.auth.Identity;
import com.zhichi.zhichibackend.common.exception.BizException;
import com.zhichi.zhichibackend.common.exception.ErrorCode;
import com.zhichi.zhichibackend.module.coupon.mapper.CouponMapper;
import com.zhichi.zhichibackend.module.coupon.vo.CouponClaimVO;
import com.zhichi.zhichibackend.module.coupon.vo.CouponTemplateVO;
import com.zhichi.zhichibackend.module.coupon.vo.UserCouponVO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 券模板写规则与领券约束（W6-3）。
 *
 * <p>内存 mapper 复现"发放总量条件更新 / 已发放锁定字段 / 已发放不可删"三条硬规则，
 * 审计写入到一个可断言的列表里——因此"每次写操作恰好一条 required 审计"也被测到了。
 *
 * <p>不启动 Spring、不连库：行锁语义（{@code FOR UPDATE}）无法在内存里复现，
 * 由 §隔离验收 的真实 HTTP + 并发用例承担；本类负责"规则判断对不对"。
 */
class CouponServiceTest {

    private static final long ADMIN_ID = 900L;

    private final Identity admin = new Identity() {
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
            return "admin".equalsIgnoreCase(role);
        }

        @Override
        public String jti() {
            return "jti-test";
        }
    };

    private FakeCouponMapper mapper;
    private FakeAuditMapper auditMapper;
    private CouponService service;

    @BeforeEach
    void setUp() {
        mapper = new FakeCouponMapper();
        auditMapper = new FakeAuditMapper();
        service = new CouponService(mapper, new AdminOperationLogger(auditMapper, admin));
    }

    /* ---------------- 新建 ---------------- */

    @Test
    @DisplayName("新建满减券：落库 + 1 条 required 审计，初始 enabled=true、claimed=0")
    void createFullCoupon() {
        CouponTemplateVO vo = service.create(ADMIN_ID, fullCoupon());

        assertThat(vo.getId()).isNotBlank();
        assertThat(vo.getCouponCode()).startsWith("CP");
        assertThat(vo.getCouponType()).isEqualTo("full");
        assertThat(vo.getDiscountUnit()).isEqualTo("amount_off");
        assertThat(vo.getClaimedCount()).isZero();
        assertThat(vo.getEnabled()).isTrue();
        assertThat(vo.getScopes()).hasSize(1);
        assertThat(auditMapper.rows).hasSize(1);
        assertThat(auditMapper.rows.get(0).getAction()).isEqualTo("coupon.template.create");
    }

    @Test
    @DisplayName("类型不自洽：满减额 > 门槛 / 折扣率 ≥10000 / 缺名称 → 400")
    void createRejectsInconsistentType() {
        Map<String, Object> overDiscount = fullCoupon();
        overDiscount.put("discountValue", 200);
        assertInvalid(overDiscount);

        Map<String, Object> badRate = new HashMap<>();
        badRate.put("couponType", "discount");
        badRate.put("name", "9折券");
        badRate.put("discountValue", 10000);
        assertInvalid(badRate);

        Map<String, Object> noName = fullCoupon();
        noName.remove("name");
        assertInvalid(noName);

        Map<String, Object> unknownKey = fullCoupon();
        unknownKey.put("createdBy", 1);
        assertInvalid(unknownKey);
    }

    @Test
    @DisplayName("无门槛券：门槛被强制为 0；折扣券：单位被强制为 rate_bp")
    void createNormalizesUnitAndThreshold() {
        Map<String, Object> free = new HashMap<>();
        free.put("couponType", "free");
        free.put("name", "无门槛 10 元");
        free.put("discountValue", 10);
        CouponTemplateVO freeVo = service.create(ADMIN_ID, free);
        assertThat(freeVo.getThresholdAmount()).isEqualByComparingTo("0");

        Map<String, Object> discount = new HashMap<>();
        discount.put("couponType", "discount");
        discount.put("name", "9 折券");
        discount.put("discountValue", 9000);
        discount.put("maxDiscountAmount", 50);
        CouponTemplateVO discountVo = service.create(ADMIN_ID, discount);
        assertThat(discountVo.getDiscountUnit()).isEqualTo("rate_bp");
        assertThat(discountVo.getMaxDiscountAmount()).isEqualByComparingTo("50");
    }

    /* ---------------- 编辑 ---------------- */

    @Test
    @DisplayName("已发放后：改券类型/门槛/减免/总量 → 409；改名称 → 通过")
    void updateLocksFieldsAfterClaimed() {
        long id = Long.parseLong(service.create(ADMIN_ID, fullCoupon()).getId());
        mapper.templates.get(0).setClaimedCount(3);

        assertConflict(id, Map.of("couponType", "free"));
        assertConflict(id, Map.of("thresholdAmount", 50));
        assertConflict(id, Map.of("discountValue", 5));
        assertConflict(id, Map.of("totalQuantity", 100));
        assertConflict(id, Map.of("perUserLimit", 3));

        CouponTemplateVO updated = service.update(id, Map.of("name", "双十一满减券"));
        assertThat(updated.getName()).isEqualTo("双十一满减券");
        assertThat(auditMapper.rows).anyMatch(r -> "coupon.template.update".equals(r.getAction()));
    }

    @Test
    @DisplayName("编辑替换范围：先删后插，最终为本次提交的集合")
    void updateReplacesScopes() {
        long id = Long.parseLong(service.create(ADMIN_ID, fullCoupon()).getId());

        CouponTemplateVO vo = service.update(id, Map.of("scopes", List.of(
                Map.of("scopeType", "craft", "scopeRefId", 22),
                Map.of("scopeType", "product", "scopeRefId", 1001))));

        assertThat(vo.getScopes()).hasSize(2);
        assertThat(vo.getScopes()).extracting(CouponTemplateVO.ScopeVO::getScopeType)
                .containsExactlyInAnyOrder("craft", "product");
    }

    /* ---------------- 上下架 / 删除 ---------------- */

    @Test
    @DisplayName("上下架：同值幂等（不写库不审计），异值生效并记审计；缺 enabled → 400")
    void toggleIsIdempotent() {
        long id = Long.parseLong(service.create(ADMIN_ID, fullCoupon()).getId());
        int auditBefore = auditMapper.rows.size();

        service.toggle(id, Map.of("enabled", true));
        assertThat(auditMapper.rows).hasSize(auditBefore);

        CouponTemplateVO off = service.toggle(id, Map.of("enabled", false));
        assertThat(off.getEnabled()).isFalse();
        assertThat(auditMapper.rows).hasSize(auditBefore + 1);

        assertThatThrownBy(() -> service.toggle(id, new HashMap<>()))
                .isInstanceOf(BizException.class)
                .extracting(e -> ((BizException) e).getErrorCode())
                .isEqualTo(ErrorCode.INVALID_PARAM);
    }

    @Test
    @DisplayName("删除：已发放 409；未发放可删且记审计")
    void deleteOnlyWhenUnclaimed() {
        long id = Long.parseLong(service.create(ADMIN_ID, fullCoupon()).getId());
        mapper.templates.get(0).setClaimedCount(1);
        assertConflict(id, null, true);

        mapper.templates.get(0).setClaimedCount(0);
        service.delete(id);
        assertThat(mapper.templates).isEmpty();
        assertThat(auditMapper.rows).anyMatch(r -> "coupon.template.delete".equals(r.getAction()));
    }

    /* ---------------- 领取 ---------------- */

    @Test
    @DisplayName("领券成功：user_coupon 落 unused、模板 claimed+1、返回券号")
    void claimSucceeds() {
        long id = Long.parseLong(service.create(ADMIN_ID, fullCoupon()).getId());

        CouponClaimVO vo = service.claim(500L, String.valueOf(id));

        assertThat(vo.getCouponNo()).startsWith("UC");
        assertThat(vo.getStatus()).isEqualTo("unused");
        assertThat(mapper.coupons).hasSize(1);
        assertThat(mapper.templates.get(0).getClaimedCount()).isEqualTo(1);
        assertThat(vo.getExpiresAt()).isEqualTo(mapper.templates.get(0).getEndsAt());
    }

    @Test
    @DisplayName("领券：超单人限领 / 已领完 / 已下架 / 未开始 / 已结束 → 409；模板不存在 → 404")
    void claimRejections() {
        long id = Long.parseLong(service.create(ADMIN_ID, fullCoupon()).getId());

        mapper.coupons.add(couponOf(500L, id));
        assertConflictOnClaim(500L, id, "单人限领");

        mapper.coupons.clear();
        mapper.templates.get(0).setTotalQuantity(1);
        mapper.templates.get(0).setClaimedCount(1);
        assertConflictOnClaim(501L, id, "已领完");

        mapper.templates.get(0).setEnabled(false);
        assertConflictOnClaim(501L, id, "已下架");
        mapper.templates.get(0).setEnabled(true);

        mapper.templates.get(0).setTotalQuantity(0);
        mapper.templates.get(0).setClaimedCount(0);
        mapper.templates.get(0).setStartsAt(LocalDateTime.now().plusDays(1));
        assertConflictOnClaim(501L, id, "尚未开始");
        mapper.templates.get(0).setStartsAt(null);

        mapper.templates.get(0).setEndsAt(LocalDateTime.now().minusMinutes(1));
        assertConflictOnClaim(501L, id, "已过有效期");

        assertThatThrownBy(() -> service.claim(501L, "999999"))
                .isInstanceOf(BizException.class)
                .extracting(e -> ((BizException) e).getErrorCode())
                .isEqualTo(ErrorCode.NOT_FOUND);
    }

    /* ---------------- 辅助 ---------------- */

    private static Map<String, Object> fullCoupon() {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("couponType", "full");
        body.put("name", "满 100 减 20");
        body.put("thresholdAmount", 100);
        body.put("discountValue", 20);
        body.put("totalQuantity", 0);
        body.put("perUserLimit", 1);
        body.put("endsAt", LocalDateTime.now().plusDays(30).withNano(0).toString());
        body.put("scopes", List.of(Map.of("scopeType", "scene", "scopeRefId", 11)));
        return body;
    }

    /* ---------------- 读侧（P0-1） ---------------- */

    @Test
    @DisplayName("我的券：未使用但已过期的推导为 expired，不依赖定时任务刷库")
    void mineDerivesExpired() {
        long id = Long.parseLong(service.create(ADMIN_ID, fullCoupon()).getId());
        CouponMapper.UserCouponRow c = couponOf(500L, id);
        c.setExpiresAt(LocalDateTime.now().minusMinutes(1));
        mapper.coupons.add(c);

        List<UserCouponVO> all = service.mine(500L, null);
        assertThat(all).hasSize(1);
        assertThat(all.get(0).getStatus()).isEqualTo("expired");

        assertThat(service.mine(500L, "unused")).isEmpty();
        assertThat(service.mine(500L, "expired")).hasSize(1);
    }

    @Test
    @DisplayName("我的券：已核销的推导为 used")
    void mineDerivesUsed() {
        long id = Long.parseLong(service.create(ADMIN_ID, fullCoupon()).getId());
        CouponMapper.UserCouponRow c = couponOf(500L, id);
        c.setStatus("used");
        c.setUsedAt(LocalDateTime.now());
        mapper.coupons.add(c);

        List<UserCouponVO> result = service.mine(500L, null);
        assertThat(result).hasSize(1);
        assertThat(result.get(0).getStatus()).isEqualTo("used");
    }

    @Test
    @DisplayName("我的券：非法状态过滤值 400")
    void mineRejectsBadStatus() {
        assertThatThrownBy(() -> service.mine(500L, "unknown"))
                .isInstanceOf(BizException.class);
    }

    @Test
    @DisplayName("模板列表：顾客只看到能领的，管理员看全量")
    void templatesVisibility() {
        long enabled = Long.parseLong(service.create(ADMIN_ID, fullCoupon()).getId());
        // 停用一个
        service.toggle(enabled, Map.of("enabled", false));

        assertThat(service.templates(500L, false, null, null)).isEmpty();
        assertThat(service.templates(null, true, null, null)).hasSize(1);
    }

    @Test
    @DisplayName("模板详情：顾客对不可领模板 404")
    void templateDetailVisibility() {
        long id = Long.parseLong(service.create(ADMIN_ID, fullCoupon()).getId());
        service.toggle(id, Map.of("enabled", false));

        assertThatThrownBy(() -> service.template(id, 500L, false))
                .isInstanceOf(BizException.class);
        assertThat(service.template(id, null, true).getId()).isEqualTo(String.valueOf(id));
    }

    /* ---------------- 辅助结束 ---------------- */

    private void assertInvalid(Map<String, Object> body) {
        assertThatThrownBy(() -> service.create(ADMIN_ID, body))
                .isInstanceOf(BizException.class)
                .extracting(e -> ((BizException) e).getErrorCode())
                .isEqualTo(ErrorCode.INVALID_PARAM);
    }

    private void assertConflict(long id, Map<String, Object> body) {
        assertConflict(id, body, false);
    }

    private void assertConflict(long id, Map<String, Object> body, boolean delete) {
        assertThatThrownBy(() -> {
            if (delete) {
                service.delete(id);
            } else {
                service.update(id, body);
            }
        }).isInstanceOf(BizException.class)
                .extracting(e -> ((BizException) e).getErrorCode())
                .isEqualTo(ErrorCode.CONFLICT);
    }

    private void assertConflictOnClaim(long userId, long id, String messagePart) {
        assertThatThrownBy(() -> service.claim(userId, String.valueOf(id)))
                .as("预期因「%s」被拒", messagePart)
                .isInstanceOf(BizException.class)
                .hasMessageContaining(messagePart)
                .extracting(e -> ((BizException) e).getErrorCode())
                .isEqualTo(ErrorCode.CONFLICT);
    }

    private static CouponMapper.UserCouponRow couponOf(long userId, long templateId) {
        CouponMapper.UserCouponRow row = new CouponMapper.UserCouponRow();
        row.setUserId(userId);
        row.setCouponTemplateId(templateId);
        row.setStatus("unused");
        return row;
    }

    /* ============================================================ 内存实现 */

    static class FakeCouponMapper implements CouponMapper {
        final List<TemplateRow> templates = new ArrayList<>();
        final List<UserCouponRow> coupons = new ArrayList<>();
        final java.util.Map<Long, List<ScopeRow>> scopesByTemplate = new HashMap<>();
        final List<PolicyRow> policies = new ArrayList<>();
        final List<ScopeRow> policyScopes = new ArrayList<>();
        private long seq = 1;

        @Override
        public TemplateRow selectTemplate(long id) {
            return templates.stream().filter(t -> t.getId() == id).findFirst().orElse(null);
        }

        @Override
        public TemplateRow selectTemplateForUpdate(long id) {
            return selectTemplate(id);
        }

        @Override
        public Long selectIdByCode(String couponCode) {
            return templates.stream().filter(t -> couponCode.equals(t.getCouponCode()))
                    .map(TemplateRow::getId).findFirst().orElse(null);
        }

        @Override
        public int insertTemplate(TemplateRow row) {
            row.setId(seq++);
            row.setClaimedCount(0);
            row.setUsedCount(0);
            row.setCreatedAt(LocalDateTime.now());
            row.setUpdatedAt(row.getCreatedAt());
            templates.add(row);
            return 1;
        }

        @Override
        public int updateTemplate(TemplateRow row) {
            TemplateRow current = selectTemplate(row.getId());
            if (current == null) {
                return 0;
            }
            current.setName(row.getName());
            current.setCouponType(row.getCouponType());
            current.setThresholdAmount(row.getThresholdAmount());
            current.setDiscountValue(row.getDiscountValue());
            current.setDiscountUnit(row.getDiscountUnit());
            current.setMaxDiscountAmount(row.getMaxDiscountAmount());
            current.setTotalQuantity(row.getTotalQuantity());
            current.setPerUserLimit(row.getPerUserLimit());
            current.setStartsAt(row.getStartsAt());
            current.setEndsAt(row.getEndsAt());
            current.setNote(row.getNote());
            return 1;
        }

        @Override
        public int updateEnabled(long id, boolean enabled) {
            TemplateRow current = selectTemplate(id);
            if (current == null) {
                return 0;
            }
            current.setEnabled(enabled);
            return 1;
        }

        @Override
        public int deleteTemplate(long id) {
            return templates.removeIf(t -> t.getId() == id) ? 1 : 0;
        }

        @Override
        public int incrementClaimed(long id) {
            TemplateRow t = selectTemplate(id);
            if (t == null) {
                return 0;
            }
            boolean unlimited = t.getTotalQuantity() == null || t.getTotalQuantity() == 0;
            if (!unlimited && t.getClaimedCount() >= t.getTotalQuantity()) {
                return 0;
            }
            t.setClaimedCount(t.getClaimedCount() + 1);
            return 1;
        }

        @Override
        public List<ScopeRow> selectScopes(long templateId) {
            return scopesByTemplate.getOrDefault(templateId, List.of());
        }

        @Override
        public int deleteScopes(long templateId) {
            List<ScopeRow> removed = scopesByTemplate.remove(templateId);
            return removed == null ? 0 : removed.size();
        }

        @Override
        public int insertScope(long templateId, String scopeType, long scopeRefId) {
            ScopeRow row = new ScopeRow();
            row.setId(seq++);
            row.setScopeType(scopeType);
            row.setScopeRefId(scopeRefId);
            scopesByTemplate.computeIfAbsent(templateId, k -> new ArrayList<>()).add(row);
            return 1;
        }

        @Override
        public int countUserCoupons(long userId, long templateId) {
            return (int) coupons.stream()
                    .filter(c -> c.getUserId() == userId && c.getCouponTemplateId() == templateId)
                    .count();
        }

        @Override
        public int insertUserCoupon(UserCouponRow row) {
            row.setId(seq++);
            row.setClaimedAt(LocalDateTime.now());
            coupons.add(row);
            return 1;
        }

        @Override
        public Long selectUserCouponIdByNo(String couponNo) {
            return coupons.stream().filter(c -> couponNo.equals(c.getCouponNo()))
                    .map(UserCouponRow::getId).findFirst().orElse(null);
        }

        @Override
        public UserCouponRow selectUserCoupon(long id) {
            return coupons.stream().filter(c -> c.getId() == id).findFirst().orElse(null);
        }

        @Override
        public Long selectShopIdByNo(String shopNo) {
            return 11L;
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
            return policyScopes;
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
            return templates.stream().filter(t -> {
                if (!onlyAvailable) {
                    return true;
                }
                if (!Boolean.TRUE.equals(t.getEnabled())) {
                    return false;
                }
                LocalDateTime now = LocalDateTime.now();
                if (t.getStartsAt() != null && now.isBefore(t.getStartsAt())) {
                    return false;
                }
                if (t.getEndsAt() != null && now.isAfter(t.getEndsAt())) {
                    return false;
                }
                int total = t.getTotalQuantity() == null ? 0 : t.getTotalQuantity();
                int claimed = t.getClaimedCount() == null ? 0 : t.getClaimedCount();
                if (total > 0 && claimed >= total) {
                    return false;
                }
                if (userId != null) {
                    int limit = t.getPerUserLimit() == null ? 1 : t.getPerUserLimit();
                    if (countUserCoupons(userId, t.getId()) >= limit) {
                        return false;
                    }
                }
                return true;
            }).toList();
        }

        @Override
        public List<UserCouponDetailRow> selectUserCoupons(long userId) {
            List<UserCouponDetailRow> out = new ArrayList<>();
            for (UserCouponRow c : coupons) {
                if (c.getUserId() != userId) {
                    continue;
                }
                TemplateRow t = selectTemplate(c.getCouponTemplateId());
                UserCouponDetailRow d = new UserCouponDetailRow();
                d.setId(c.getId());
                d.setCouponNo(c.getCouponNo());
                d.setUserId(c.getUserId());
                d.setCouponTemplateId(c.getCouponTemplateId());
                d.setStatus(c.getStatus());
                d.setClaimedAt(c.getClaimedAt());
                d.setUsedAt(c.getUsedAt());
                d.setExpiresAt(c.getExpiresAt());
                if (t != null) {
                    d.setTemplateName(t.getName());
                    d.setCouponType(t.getCouponType());
                    d.setThresholdAmount(t.getThresholdAmount());
                    d.setDiscountValue(t.getDiscountValue());
                    d.setDiscountUnit(t.getDiscountUnit());
                    d.setMaxDiscountAmount(t.getMaxDiscountAmount());
                    d.setNote(t.getNote());
                    d.setStartsAt(t.getStartsAt());
                    d.setEndsAt(t.getEndsAt());
                    d.setEnabled(t.getEnabled());
                }
                out.add(d);
            }
            return out;
        }

        @Override
        public List<PolicyRow> selectPoliciesByShop(long shopId) {
            return policies.stream().filter(p -> p.getShopId() == shopId).toList();
        }

        @Override
        public List<ScopeRow> selectScopesByTemplateIds(List<Long> templateIds) {
            List<ScopeRow> out = new ArrayList<>();
            scopesByTemplate.forEach((tid, rows) -> {
                if (templateIds.contains(tid)) {
                    rows.forEach(r -> {
                        r.setTemplateId(tid);
                        out.add(r);
                    });
                }
            });
            return out;
        }

        @Override
        public List<ScopeRow> selectPolicyScopesByPolicyIds(List<Long> policyIds) {
            List<ScopeRow> out = new ArrayList<>();
            for (ScopeRow row : policyScopes) {
                if (policyIds.contains(row.getPolicyId())) {
                    out.add(row);
                }
            }
            return out;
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
