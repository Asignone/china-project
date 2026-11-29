package com.zhichi.zhichibackend.module.coupon.dto;

import com.zhichi.zhichibackend.common.exception.BizException;
import com.zhichi.zhichibackend.common.exception.ErrorCode;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 店铺券接受设置入参（W6-3，{@code PUT /shops/{sid}/coupon-scopes/{tplId}}）。
 *
 * <p>整单覆盖语义：本次请求就是该店铺对该模板的<b>完整</b>设置（未传字段取默认值），
 * 不是"部分更新"。理由：店铺券策略只有一个接受开关 + 一个门槛 + 一组范围，
 * 部分更新会让"想清空范围"表达不出来（传空数组与不传无法区分）。
 */
public final class CouponScopeInput {

    private static final Set<String> ALLOWED_KEYS = Set.of("accepted", "minThreshold", "note", "scopes");
    private static final Set<String> SCOPE_TYPES = Set.of("scene", "craft", "craft_sub", "product");
    private static final int NOTE_MAX = 255;
    private static final int SCOPE_MAX = 50;

    private boolean accepted = true;
    private BigDecimal minThreshold = BigDecimal.ZERO;
    private String note = "";
    private List<CouponTemplateInput.Scope> scopes = List.of();

    public static CouponScopeInput from(Map<String, Object> body) {
        CouponScopeInput in = new CouponScopeInput();
        if (body == null) {
            return in;
        }
        for (String key : body.keySet()) {
            if (!ALLOWED_KEYS.contains(key)) {
                throw BizException.invalidParam("不支持的字段：" + key);
            }
        }
        if (body.containsKey("accepted")) {
            Object v = body.get("accepted");
            if (!(v instanceof Boolean b)) {
                throw BizException.invalidParam("accepted 必须为布尔值");
            }
            in.accepted = b;
        }
        if (body.containsKey("minThreshold")) {
            Object v = body.get("minThreshold");
            if (v != null) {
                try {
                    in.minThreshold = new BigDecimal(String.valueOf(v).trim());
                } catch (NumberFormatException e) {
                    throw BizException.invalidParam("minThreshold 必须是数字");
                }
                if (in.minThreshold.signum() < 0) {
                    throw BizException.invalidParam("minThreshold 不能为负数");
                }
            }
        }
        if (body.containsKey("note")) {
            Object v = body.get("note");
            String s = v == null ? "" : String.valueOf(v).trim();
            if (s.length() > NOTE_MAX) {
                throw new BizException(ErrorCode.INVALID_PARAM, "备注不能超过 " + NOTE_MAX + " 个字符");
            }
            in.note = s;
        }
        if (body.containsKey("scopes")) {
            in.scopes = parseScopes(body.get("scopes"));
        }
        return in;
    }

    private static List<CouponTemplateInput.Scope> parseScopes(Object value) {
        if (value == null) {
            return List.of();
        }
        if (!(value instanceof List<?> list)) {
            throw BizException.invalidParam("scopes 必须是数组");
        }
        if (list.size() > SCOPE_MAX) {
            throw BizException.invalidParam("适用范围最多 " + SCOPE_MAX + " 条");
        }
        List<CouponTemplateInput.Scope> result = new ArrayList<>();
        Set<String> seen = new LinkedHashSet<>();
        for (Object item : list) {
            if (!(item instanceof Map<?, ?> map)) {
                throw BizException.invalidParam("scopes 每项必须是 {scopeType, scopeRefId}");
            }
            Object type = map.get("scopeType");
            Object ref = map.get("scopeRefId");
            String scopeType = type == null ? null : String.valueOf(type).trim();
            if (scopeType == null || !SCOPE_TYPES.contains(scopeType)) {
                throw BizException.invalidParam("scopeType 只支持 scene / craft / craft_sub / product");
            }
            long refId;
            try {
                refId = ref instanceof Number n ? n.longValue() : Long.parseLong(String.valueOf(ref).trim());
            } catch (RuntimeException e) {
                throw BizException.invalidParam("scopeRefId 必须是正整数");
            }
            if (refId <= 0) {
                throw BizException.invalidParam("scopeRefId 必须是正整数");
            }
            if (!seen.add(scopeType + ":" + refId)) {
                throw BizException.invalidParam("适用范围有重复项：" + scopeType + "/" + refId);
            }
            result.add(new CouponTemplateInput.Scope(scopeType, refId));
        }
        return result;
    }

    public boolean isAccepted() {
        return accepted;
    }

    public BigDecimal getMinThreshold() {
        return minThreshold;
    }

    public String getNote() {
        return note;
    }

    public List<CouponTemplateInput.Scope> getScopes() {
        return scopes;
    }
}
