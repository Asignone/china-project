package com.zhichi.zhichibackend.module.coupon.dto;

import com.zhichi.zhichibackend.common.exception.BizException;
import com.zhichi.zhichibackend.common.exception.ErrorCode;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 券模板写入参数（W6-3，{@code POST /coupons/templates} 与 {@code PATCH .../{id}} 共用）。
 *
 * <p><b>为什么直接解析 Map</b>：PATCH 必须区分「字段未传」与「显式传空」——未传保持原值。
 * 与 {@code AddressInput} / {@code ProductManageService} 同一做法。
 *
 * <p><b>类型与单位必须自洽</b>（不接受"前端自己算"）：
 * <table border="1">
 *   <tr><th>coupon_type</th><th>threshold_amount</th><th>discount_unit</th><th>discount_value</th></tr>
 *   <tr><td>full 满减</td><td>&gt; 0</td><td>amount_off</td><td>&gt; 0 且 ≤ 门槛</td></tr>
 *   <tr><td>free 无门槛</td><td>= 0</td><td>amount_off</td><td>&gt; 0</td></tr>
 *   <tr><td>discount 折扣</td><td>≥ 0（可为 0）</td><td>rate_bp</td><td>0 &lt; v &lt; 10000（9000 = 9 折）</td></tr>
 * </table>
 *
 * <p>金额一律 {@link BigDecimal}；{@code discount_value} 列是 {@code decimal(12,4)}，
 * 因此折扣率允许 4 位小数（如 8750 = 8.75 折）。
 */
public final class CouponTemplateInput {

    private static final Set<String> ALLOWED_KEYS = Set.of(
            "couponType", "name", "thresholdAmount", "discountValue", "discountUnit",
            "maxDiscountAmount", "totalQuantity", "perUserLimit", "note",
            "startsAt", "endsAt", "scopes");

    private static final Set<String> TYPES = Set.of("full", "discount", "free");
    private static final Set<String> SCOPE_TYPES = Set.of("scene", "craft", "craft_sub", "product");

    private static final int NAME_MAX = 64;
    private static final int NOTE_MAX = 255;
    private static final int SCOPE_MAX = 50;
    private static final BigDecimal MAX_AMOUNT = new BigDecimal("999999.99");

    private boolean couponTypePresent;
    private String couponType;

    private boolean namePresent;
    private String name;

    private boolean thresholdAmountPresent;
    private BigDecimal thresholdAmount;

    private boolean discountValuePresent;
    private BigDecimal discountValue;

    private boolean discountUnitPresent;
    private String discountUnit;

    private boolean maxDiscountAmountPresent;
    private BigDecimal maxDiscountAmount;

    private boolean totalQuantityPresent;
    private Integer totalQuantity;

    private boolean perUserLimitPresent;
    private Integer perUserLimit;

    private boolean notePresent;
    private String note;

    private boolean startsAtPresent;
    private LocalDateTime startsAt;

    private boolean endsAtPresent;
    private LocalDateTime endsAt;

    private boolean scopesPresent;
    private List<Scope> scopes;

    private CouponTemplateInput() {
    }

    /** 适用范围条目（{@code scope_type} + {@code scope_ref_id}）。 */
    public record Scope(String scopeType, long scopeRefId) {
    }

    public static CouponTemplateInput from(Map<String, Object> body) {
        CouponTemplateInput in = new CouponTemplateInput();
        if (body == null || body.isEmpty()) {
            return in;
        }
        for (String key : body.keySet()) {
            if (!ALLOWED_KEYS.contains(key)) {
                throw BizException.invalidParam("不支持的字段：" + key);
            }
        }

        if (body.containsKey("couponType")) {
            in.couponTypePresent = true;
            in.couponType = text(body.get("couponType"), "券类型", 16);
        }
        if (body.containsKey("name")) {
            in.namePresent = true;
            in.name = text(body.get("name"), "券名称", NAME_MAX);
        }
        if (body.containsKey("thresholdAmount")) {
            in.thresholdAmountPresent = true;
            in.thresholdAmount = amount(body.get("thresholdAmount"), "使用门槛");
        }
        if (body.containsKey("discountValue")) {
            in.discountValuePresent = true;
            in.discountValue = amount(body.get("discountValue"), "减免值");
        }
        if (body.containsKey("discountUnit")) {
            in.discountUnitPresent = true;
            in.discountUnit = text(body.get("discountUnit"), "减免单位", 16);
        }
        if (body.containsKey("maxDiscountAmount")) {
            in.maxDiscountAmountPresent = true;
            in.maxDiscountAmount = body.get("maxDiscountAmount") == null
                    ? null : amount(body.get("maxDiscountAmount"), "最高减免");
        }
        if (body.containsKey("totalQuantity")) {
            in.totalQuantityPresent = true;
            in.totalQuantity = intValue(body.get("totalQuantity"), "发行总量");
        }
        if (body.containsKey("perUserLimit")) {
            in.perUserLimitPresent = true;
            in.perUserLimit = intValue(body.get("perUserLimit"), "单人限领");
        }
        if (body.containsKey("note")) {
            in.notePresent = true;
            in.note = body.get("note") == null ? "" : text(body.get("note"), "券说明", NOTE_MAX);
        }
        if (body.containsKey("startsAt")) {
            in.startsAtPresent = true;
            in.startsAt = time(body.get("startsAt"), "生效开始时间");
        }
        if (body.containsKey("endsAt")) {
            in.endsAtPresent = true;
            in.endsAt = time(body.get("endsAt"), "生效结束时间");
        }
        if (body.containsKey("scopes")) {
            in.scopesPresent = true;
            in.scopes = scopes(body.get("scopes"));
        }
        return in;
    }

    /**
     * 构造"仅用于整体校验"的实例（编辑时把合并后的完整快照交给 {@link #validateTypeConsistency()}）。
     *
     * <p>不直接复用 {@link #from(Map)}：那要求调用方拼一个 Map，反而更容易拼错字段名。
     */
    public static CouponTemplateInput forValidation(String couponType, BigDecimal thresholdAmount,
                                                    BigDecimal discountValue, BigDecimal maxDiscountAmount) {
        CouponTemplateInput in = new CouponTemplateInput();
        in.couponType = couponType;
        in.thresholdAmount = thresholdAmount;
        in.discountValue = discountValue;
        in.maxDiscountAmount = maxDiscountAmount;
        return in;
    }

    /** 新建：全部必填项与类型自洽校验。 */
    public void validateForCreate() {
        if (couponType == null) {
            throw BizException.invalidParam("请选择券类型（full / discount / free）");
        }
        if (!TYPES.contains(couponType)) {
            throw BizException.invalidParam("券类型只支持 full / discount / free");
        }
        if (name == null) {
            throw BizException.invalidParam("请填写券名称");
        }
        if (totalQuantity == null) {
            totalQuantity = 0;
        }
        if (perUserLimit == null) {
            perUserLimit = 1;
        }
        intValueRange(totalQuantity, 0, 100_000_000, "发行总量");
        intValueRange(perUserLimit, 1, 1000, "单人限领");
        validateTypeConsistency();
        validateWindow(startsAt, endsAt, true);
    }

    /**
     * 编辑：只校验"传了的字段"，未传的保持原值。
     *
     * <p>类型相关的一致性（门槛/单位/减免）由服务层在合并后的完整快照上再校验一次
     * ——PATCH 只改一个字段时，单看请求体无法判断整体是否自洽。
     */
    public void validatePresentFields() {
        if (couponTypePresent && (couponType == null || !TYPES.contains(couponType))) {
            throw BizException.invalidParam("券类型只支持 full / discount / free");
        }
        if (namePresent && name == null) {
            throw BizException.invalidParam("券名称不能为空");
        }
        if (totalQuantityPresent) {
            intValueRange(totalQuantity, 0, 100_000_000, "发行总量");
        }
        if (perUserLimitPresent) {
            intValueRange(perUserLimit, 1, 1000, "单人限领");
        }
        if (discountUnitPresent && discountUnit != null
                && !"amount_off".equals(discountUnit) && !"rate_bp".equals(discountUnit)) {
            throw BizException.invalidParam("减免单位只支持 amount_off / rate_bp");
        }
    }

    /** 在"合并后的完整快照"上校验类型自洽（新建与编辑共用）。 */
    public void validateTypeConsistency() {
        switch (couponType) {
            case "full" -> {
                discountUnit = "amount_off";
                if (thresholdAmount == null || thresholdAmount.signum() <= 0) {
                    throw BizException.invalidParam("满减券必须填写大于 0 的使用门槛");
                }
                if (discountValue == null || discountValue.signum() <= 0) {
                    throw BizException.invalidParam("满减券必须填写大于 0 的减免金额");
                }
                if (discountValue.compareTo(thresholdAmount) > 0) {
                    throw BizException.invalidParam("减免金额不能大于使用门槛");
                }
                maxDiscountAmount = null;
            }
            case "free" -> {
                discountUnit = "amount_off";
                thresholdAmount = BigDecimal.ZERO;
                if (discountValue == null || discountValue.signum() <= 0) {
                    throw BizException.invalidParam("无门槛券必须填写大于 0 的减免金额");
                }
                maxDiscountAmount = null;
            }
            case "discount" -> {
                discountUnit = "rate_bp";
                if (discountValue == null
                        || discountValue.signum() <= 0
                        || discountValue.compareTo(new BigDecimal("10000")) >= 0) {
                    throw BizException.invalidParam("折扣率需在 0 与 10000 之间（9000 = 9 折）");
                }
                if (thresholdAmount == null) {
                    thresholdAmount = BigDecimal.ZERO;
                }
                if (maxDiscountAmount != null && maxDiscountAmount.signum() <= 0) {
                    throw BizException.invalidParam("最高减免必须大于 0（不封顶请不传该字段）");
                }
            }
            default -> throw BizException.invalidParam("券类型只支持 full / discount / free");
        }
    }

    public void validateWindow(LocalDateTime start, LocalDateTime end, boolean strict) {
        if (end != null && start != null && !end.isAfter(start)) {
            throw BizException.invalidParam("结束时间必须晚于开始时间");
        }
        if (strict && end != null && end.isBefore(LocalDateTime.now())) {
            throw BizException.invalidParam("结束时间不能早于当前时间");
        }
    }

    /* ---------------- 解析辅助 ---------------- */

    private static String text(Object value, String label, int max) {
        if (value == null) {
            return null;
        }
        String s = String.valueOf(value).trim();
        if (s.isEmpty()) {
            return null;
        }
        if (s.length() > max) {
            throw new BizException(ErrorCode.INVALID_PARAM, label + "不能超过 " + max + " 个字符");
        }
        return s;
    }

    private static BigDecimal amount(Object value, String label) {
        if (value == null) {
            throw BizException.invalidParam("请填写" + label);
        }
        BigDecimal decimal;
        try {
            decimal = value instanceof BigDecimal bd ? bd : new BigDecimal(String.valueOf(value).trim());
        } catch (NumberFormatException e) {
            throw BizException.invalidParam(label + "必须是数字");
        }
        if (decimal.signum() < 0) {
            throw BizException.invalidParam(label + "不能为负数");
        }
        if (decimal.compareTo(MAX_AMOUNT) > 0) {
            throw BizException.invalidParam(label + "超出可接受范围");
        }
        return decimal.setScale(Math.min(decimal.scale(), 4), java.math.RoundingMode.HALF_UP);
    }

    private static Integer intValue(Object value, String label) {
        if (value == null) {
            return null;
        }
        try {
            return value instanceof Number n ? n.intValue() : Integer.parseInt(String.valueOf(value).trim());
        } catch (NumberFormatException e) {
            throw BizException.invalidParam(label + "必须是整数");
        }
    }

    private static void intValueRange(Integer value, int min, int max, String label) {
        if (value == null || value < min || value > max) {
            throw new BizException(ErrorCode.INVALID_PARAM,
                    label + "需在 " + min + "–" + max + " 之间");
        }
    }

    private static LocalDateTime time(Object value, String label) {
        if (value == null) {
            return null;
        }
        String s = String.valueOf(value).trim();
        if (s.isEmpty()) {
            return null;
        }
        try {
            return LocalDateTime.parse(s);
        } catch (DateTimeParseException ignored) {
            // 兼容 "yyyy-MM-dd HH:mm:ss"（前端 date picker 常见格式）
        }
        try {
            return LocalDateTime.parse(s.replace(' ', 'T'));
        } catch (DateTimeParseException e) {
            throw BizException.invalidParam(label + "格式应为 yyyy-MM-dd HH:mm:ss 或 ISO-8601");
        }
    }

    @SuppressWarnings("unchecked")
    private static List<Scope> scopes(Object value) {
        if (value == null) {
            return List.of();
        }
        if (!(value instanceof List<?> list)) {
            throw BizException.invalidParam("scopes 必须是数组");
        }
        if (list.size() > SCOPE_MAX) {
            throw BizException.invalidParam("适用范围最多 " + SCOPE_MAX + " 条");
        }
        List<Scope> result = new ArrayList<>();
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
            result.add(new Scope(scopeType, refId));
        }
        return result;
    }

    /* ---------------- getter ---------------- */

    public boolean isCouponTypePresent() {
        return couponTypePresent;
    }

    public String getCouponType() {
        return couponType;
    }

    public void setCouponType(String couponType) {
        this.couponType = couponType;
    }

    public boolean isNamePresent() {
        return namePresent;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public boolean isThresholdAmountPresent() {
        return thresholdAmountPresent;
    }

    public BigDecimal getThresholdAmount() {
        return thresholdAmount;
    }

    public void setThresholdAmount(BigDecimal thresholdAmount) {
        this.thresholdAmount = thresholdAmount;
    }

    public boolean isDiscountValuePresent() {
        return discountValuePresent;
    }

    public BigDecimal getDiscountValue() {
        return discountValue;
    }

    public void setDiscountValue(BigDecimal discountValue) {
        this.discountValue = discountValue;
    }

    public boolean isDiscountUnitPresent() {
        return discountUnitPresent;
    }

    public String getDiscountUnit() {
        return discountUnit;
    }

    public boolean isMaxDiscountAmountPresent() {
        return maxDiscountAmountPresent;
    }

    public BigDecimal getMaxDiscountAmount() {
        return maxDiscountAmount;
    }

    public void setMaxDiscountAmount(BigDecimal value) {
        this.maxDiscountAmount = value;
    }

    public boolean isTotalQuantityPresent() {
        return totalQuantityPresent;
    }

    public Integer getTotalQuantity() {
        return totalQuantity;
    }

    public void setTotalQuantity(Integer totalQuantity) {
        this.totalQuantity = totalQuantity;
    }

    public boolean isPerUserLimitPresent() {
        return perUserLimitPresent;
    }

    public Integer getPerUserLimit() {
        return perUserLimit;
    }

    public void setPerUserLimit(Integer perUserLimit) {
        this.perUserLimit = perUserLimit;
    }

    public boolean isNotePresent() {
        return notePresent;
    }

    public String getNote() {
        return note;
    }

    public void setNote(String note) {
        this.note = note;
    }

    public boolean isStartsAtPresent() {
        return startsAtPresent;
    }

    public LocalDateTime getStartsAt() {
        return startsAt;
    }

    public void setStartsAt(LocalDateTime startsAt) {
        this.startsAt = startsAt;
    }

    public boolean isEndsAtPresent() {
        return endsAtPresent;
    }

    public LocalDateTime getEndsAt() {
        return endsAt;
    }

    public void setEndsAt(LocalDateTime endsAt) {
        this.endsAt = endsAt;
    }

    public boolean isScopesPresent() {
        return scopesPresent;
    }

    public List<Scope> getScopes() {
        return scopes;
    }

    public void setScopes(List<Scope> scopes) {
        this.scopes = scopes;
    }
}
