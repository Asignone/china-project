package com.zhichi.zhichibackend.module.coupon.service;

import com.zhichi.zhichibackend.common.audit.AdminOperationLogger;
import com.zhichi.zhichibackend.common.auth.ShopGuard;
import com.zhichi.zhichibackend.common.exception.BizException;
import com.zhichi.zhichibackend.common.exception.ErrorCode;
import com.zhichi.zhichibackend.module.coupon.dto.CouponScopeInput;
import com.zhichi.zhichibackend.module.coupon.dto.CouponTemplateInput;
import com.zhichi.zhichibackend.module.coupon.mapper.CouponMapper;
import com.zhichi.zhichibackend.module.coupon.vo.CouponTemplateVO;
import com.zhichi.zhichibackend.module.coupon.vo.ShopCouponScopeVO;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 店铺券接受设置（W6-3，{@code PUT /shops/{sid}/coupon-scopes/{tplId}}）。
 *
 * <p><b>归属</b>：路由级只判"是不是匠人"（ARTISAN/ADMIN），"这家店是不是你的" 由
 * {@link ShopGuard#requireMember} 判定，非成员一律 <b>404</b>（不确认店铺存在）——
 * 这是全项目统一口径，本服务不另造 403。
 *
 * <p><b>整单覆盖</b>：请求体即该店铺对该模板的完整设置；范围（scopes）先删后插，
 * 保证"清空范围"可以被表达（部分更新区分不了"不传"与"传空数组"）。
 *
 * <p><b>跨店防护</b>：模板必须存在且启用；店铺只能设置<b>自己</b>的策略行
 * （{@code uk_shop_tpl} 唯一键按 shop_id + template_id 落行），不存在"替别家店接受券"的入口。
 */
@Service
public class CouponScopeService {

    private static final Logger log = LoggerFactory.getLogger(CouponScopeService.class);

    private static final String ACTION_SCOPE = "coupon.scope.update";

    private final CouponMapper mapper;
    private final ShopGuard shopGuard;
    private final AdminOperationLogger audit;

    public CouponScopeService(CouponMapper mapper, ShopGuard shopGuard, AdminOperationLogger audit) {
        this.mapper = mapper;
        this.shopGuard = shopGuard;
        this.audit = audit;
    }

    @Transactional
    public ShopCouponScopeVO setScope(String rawSid, String rawTemplateId, Map<String, Object> body) {
        long shopId = resolveShopId(rawSid);
        shopGuard.requireMember(shopId);

        long templateId;
        try {
            templateId = Long.parseLong(rawTemplateId);
        } catch (NumberFormatException e) {
            throw BizException.invalidParam("模板编号必须是数字");
        }
        CouponMapper.TemplateRow template = mapper.selectTemplate(templateId);
        if (template == null) {
            throw BizException.invalidParam("券模板不存在");
        }
        if (!Boolean.TRUE.equals(template.getEnabled())) {
            throw new BizException(ErrorCode.CONFLICT, "该券已下架，不能设置适用范围");
        }

        CouponScopeInput in = CouponScopeInput.from(body);

        Map<String, Object> before = snapshot(shopId, templateId);
        mapper.upsertPolicy(shopId, templateId, in.isAccepted(), in.getMinThreshold(), in.getNote());
        CouponMapper.PolicyRow policy = mapper.selectPolicy(shopId, templateId);
        if (policy == null) {
            throw new BizException(ErrorCode.INTERNAL_ERROR);
        }
        mapper.deletePolicyScopes(policy.getId());
        for (CouponTemplateInput.Scope scope : in.getScopes()) {
            mapper.insertPolicyScope(policy.getId(), scope.scopeType(), scope.scopeRefId());
        }
        Map<String, Object> after = snapshot(shopId, templateId);

        audit.logRequired(ACTION_SCOPE, "shop_coupon_policy",
                shopId + ":" + template.getCouponCode(), before, after);
        log.info("店铺券范围更新 shopId={} templateId={} accepted={} scopes={}",
                shopId, templateId, in.isAccepted(), in.getScopes().size());
        return read(shopId, templateId);
    }

    /** 读回当前设置（写接口的返回体，也供未来读接口复用）。 */
    public ShopCouponScopeVO read(long shopId, long templateId) {
        CouponMapper.PolicyRow policy = mapper.selectPolicy(shopId, templateId);
        ShopCouponScopeVO vo = new ShopCouponScopeVO();
        vo.setShopId(String.valueOf(shopId));
        vo.setTemplateId(String.valueOf(templateId));
        if (policy == null) {
            // 未设置过的店铺：按"未接受 + 0 门槛 + 空范围"返回，而不是 404
            // ——前端在"首次进入设置页"时需要一份可回填的默认值。
            vo.setAccepted(false);
            vo.setMinThreshold(java.math.BigDecimal.ZERO);
            vo.setNote("");
            vo.setScopes(List.of());
            return vo;
        }
        vo.setAccepted(Boolean.TRUE.equals(policy.getAccepted()));
        vo.setMinThreshold(policy.getMinThreshold() == null
                ? java.math.BigDecimal.ZERO : policy.getMinThreshold());
        vo.setNote(policy.getNote() == null ? "" : policy.getNote());
        vo.setUpdatedAt(policy.getUpdatedAt());
        List<CouponTemplateVO.ScopeVO> scopes = new ArrayList<>();
        for (CouponMapper.ScopeRow row : mapper.selectPolicyScopes(policy.getId())) {
            CouponTemplateVO.ScopeVO s = new CouponTemplateVO.ScopeVO();
            s.setScopeType(row.getScopeType());
            s.setScopeRefId(String.valueOf(row.getScopeRefId()));
            s.setScopeCode(row.getScopeCode());
            s.setScopeName(row.getScopeName());
            scopes.add(s);
        }
        vo.setScopes(scopes);
        return vo;
    }

    /**
     * 店铺已设置过的全部券策略（P0-1 读侧）。
     *
     * <p>只返回"设置过"的模板；没设置过的由前端按默认值展示（accepted=true, 0 门槛, 空范围），
     * 与 {@link #read} 的"首次进入给默认值"保持一致。
     *
     * <p>范围是批量查的（selectPolicyScopesByPolicyIds），店铺设置 20 张券也只多一次 SQL。
     */
    public List<ShopCouponScopeVO> list(String rawSid) {
        long shopId = resolveShopId(rawSid);
        List<CouponMapper.PolicyRow> policies = mapper.selectPoliciesByShop(shopId);
        if (policies.isEmpty()) {
            return List.of();
        }
        List<Long> policyIds = new ArrayList<>(policies.size());
        for (CouponMapper.PolicyRow policy : policies) {
            policyIds.add(policy.getId());
        }
        Map<Long, List<CouponTemplateVO.ScopeVO>> scopes = new LinkedHashMap<>();
        for (CouponMapper.ScopeRow row : mapper.selectPolicyScopesByPolicyIds(policyIds)) {
            CouponTemplateVO.ScopeVO s = new CouponTemplateVO.ScopeVO();
            s.setScopeType(row.getScopeType());
            s.setScopeRefId(String.valueOf(row.getScopeRefId()));
            s.setScopeCode(row.getScopeCode());
            s.setScopeName(row.getScopeName());
            scopes.computeIfAbsent(row.getPolicyId(), k -> new ArrayList<>()).add(s);
        }

        List<ShopCouponScopeVO> list = new ArrayList<>(policies.size());
        for (CouponMapper.PolicyRow policy : policies) {
            ShopCouponScopeVO vo = new ShopCouponScopeVO();
            vo.setShopId(String.valueOf(shopId));
            vo.setTemplateId(String.valueOf(policy.getCouponTemplateId()));
            vo.setAccepted(Boolean.TRUE.equals(policy.getAccepted()));
            vo.setMinThreshold(policy.getMinThreshold() == null
                    ? java.math.BigDecimal.ZERO : policy.getMinThreshold());
            vo.setNote(policy.getNote() == null ? "" : policy.getNote());
            vo.setUpdatedAt(policy.getUpdatedAt());
            vo.setScopes(scopes.getOrDefault(policy.getId(), List.of()));
            list.add(vo);
        }
        return list;
    }

    /**
     * 按店铺编号读取单个模板的设置（P0-1 读侧）。
     *
     * <p>读权限按 D1 批准口径：任意登录用户可读（结算是顾客侧动作，需要判断券是否被店铺接受）；
     * 写入仍走 {@link #setScope}，内部 {@code shopGuard.requireMember}，权限没有放宽。
     */
    public ShopCouponScopeVO readByShopNo(String rawSid, long templateId) {
        return read(resolveShopId(rawSid), templateId);
    }

    private long resolveShopId(String rawSid) {
        if (rawSid == null || rawSid.isBlank()) {
            throw BizException.notFound("店铺");
        }
        Long id = mapper.selectShopIdByNo(rawSid);
        if (id == null) {
            throw BizException.notFound("店铺");
        }
        return id;
    }

    private Map<String, Object> snapshot(long shopId, long templateId) {
        CouponMapper.PolicyRow policy = mapper.selectPolicy(shopId, templateId);
        Map<String, Object> map = new LinkedHashMap<>();
        if (policy == null) {
            map.put("accepted", null);
            map.put("minThreshold", null);
            map.put("scopeCount", 0);
            return map;
        }
        map.put("accepted", policy.getAccepted());
        map.put("minThreshold", policy.getMinThreshold());
        map.put("note", policy.getNote());
        map.put("scopeCount", mapper.selectPolicyScopes(policy.getId()).size());
        return map;
    }
}
