package com.zhichi.zhichibackend.module.setting.service;

import com.zhichi.zhichibackend.common.exception.BizException;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 平台参数的<b>唯一白名单</b>（P6 · 平台设置）。
 *
 * <p>为什么需要它：{@code platform_setting} 是任意键值表，若接口接受任意 key，
 * 等于把配置表变成"谁都能写任意语义"的黑洞。本类把"允许读写的键、类型、取值范围、
 * 归属分组、默认值"钉死在代码里，接口只接受这里声明过的键。
 *
 * <p>与页面的关系：页面（{@code admin-settings}）仍持有展示元数据（文案/单位/提示），
 * <b>校验以本类为准</b>——前端范围校验只是体验，真正的边界在这里。
 *
 * <p>取值语义遵循库注释：{@code platform_fee_rate} 是 0–1 的比率（0.06 = 6%），
 * 不是百分数；{@code notice_scope} 用库取值 all / customer / artisan。
 */
public final class SettingSchema {

    /** 值类型，与 {@code platform_setting.value_type} 对齐。 */
    public enum ValueType {
        NUMBER, BOOLEAN, STRING, ENUM
    }

    /** 一条参数定义。数值型用 min/max 限定范围，枚举型用 options 限定取值。 */
    public record Definition(String key,
                             String groupCode,
                             ValueType type,
                             Object defaultValue,
                             BigDecimal min,
                             BigDecimal max,
                             boolean integer,
                             List<String> options,
                             String label) {
    }

    /** 分组顺序（页面 Tab 顺序），只用于返回时的稳定排序。 */
    public static final List<String> GROUP_ORDER =
            List.of("trade", "settle", "audit", "risk", "notice", "ops");

    private static final Map<String, Definition> DEFS = new LinkedHashMap<>();

    private static void num(String key, String group, Number def, long min, long max, String label) {
        DEFS.put(key, new Definition(key, group, ValueType.NUMBER, def,
                BigDecimal.valueOf(min), BigDecimal.valueOf(max), true, null, label));
    }

    private static void decimal(String key, String group, Number def, String min, String max, String label) {
        DEFS.put(key, new Definition(key, group, ValueType.NUMBER, def,
                new BigDecimal(min), new BigDecimal(max), false, null, label));
    }

    private static void bool(String key, String group, boolean def, String label) {
        DEFS.put(key, new Definition(key, group, ValueType.BOOLEAN, def, null, null, false, null, label));
    }

    private static void text(String key, String group, String def, String label) {
        DEFS.put(key, new Definition(key, group, ValueType.STRING, def, null, null, false, null, label));
    }

    private static void enums(String key, String group, String def, List<String> options, String label) {
        DEFS.put(key, new Definition(key, group, ValueType.ENUM, def, null, null, false, options, label));
    }

    static {
        // —— 交易规则 ——（ship_limit / aftersale_auto_agree_hours 为库中已有键）
        num("ship_limit", "trade", 48, 1, 720, "发货时限（小时）");
        num("aftersale_auto_agree_hours", "trade", 48, 1, 168, "售后自动同意时限（小时）");
        num("auto_confirm_days", "trade", 7, 1, 90, "发货后自动确认收货（天）");
        num("return_window_days", "trade", 7, 1, 90, "无理由退换窗口（天）");
        bool("support_refund_only", "trade", true, "支持仅退款");
        bool("support_exchange", "trade", true, "支持换货");
        bool("full_refund_only", "trade", false, "仅支持整单退款");

        // —— 结算佣金 ——（platform_fee_rate 为库中已有键，0–1 比率）
        enums("settle_cycle", "settle", "T+1", List.of("T+1", "T+3", "T+7", "WEEK", "MONTH"), "结算周期");
        // 出厂默认取库里既有的 0.06（6%）：恢复默认不能把平台佣金从 6% 悄悄改成 0，
        // 那是修改存量经营参数，不是"恢复默认"。
        decimal("platform_fee_rate", "settle", 0.06, "0", "0.3", "平台佣金比率（0–1）");
        num("min_withdraw_amount", "settle", 100, 0, 100000, "最低提现金额（元）");
        bool("auto_settle", "settle", true, "自动结算");

        // —— 审核策略 ——
        bool("audit_shop", "audit", true, "入驻需资质审核");
        bool("audit_works", "audit", true, "作品需平台审核");
        bool("audit_auto_vip", "audit", true, "认证匠人先发后审");
        num("reaudit_days", "audit", 365, 30, 1095, "资质年审周期（天）");
        bool("reject_freeze", "audit", true, "驳回后冻结店铺");

        // —— 风控阈值 ——（big_amount 为库中已有键）
        num("big_amount", "risk", 3000, 100, 1000000, "大额订单阈值（元）");
        num("repeat_times", "risk", 3, 2, 50, "短时多单判定（次）");
        bool("auto_freeze", "risk", false, "自动冻结高风险订单");
        num("dispute_escalate_hours", "risk", 24, 4, 168, "售后未受理自动升级（小时）");

        // —— 平台公告 ——（notice_scope 取库取值，供公告新建时的默认定向）
        bool("notice_enabled", "notice", true, "启用平台公告");
        text("notice_text", "notice",
                "执瓷平台「秋日茶器季」活动进行中，参与作品可获首页曝光资源位。", "公告内容");
        enums("notice_scope", "notice", "all", List.of("all", "customer", "artisan"), "公告默认定向");

        // —— 运营开关 ——
        bool("allow_register", "ops", true, "开放注册");
        bool("allow_wechat_login", "ops", true, "开放微信登录");
        bool("maintenance_mode", "ops", false, "维护模式");
        bool("show_ads", "ops", true, "展示广告位");
        bool("show_recommend", "ops", true, "展示推荐位");
    }

    private SettingSchema() {
    }

    public static boolean supports(String key) {
        return key != null && DEFS.containsKey(key);
    }

    public static Definition get(String key) {
        return DEFS.get(key);
    }

    /** 全部定义（按分组顺序，组内按声明顺序）。 */
    public static List<Definition> all() {
        return DEFS.values().stream()
                .sorted((a, b) -> {
                    int ga = GROUP_ORDER.indexOf(a.groupCode());
                    int gb = GROUP_ORDER.indexOf(b.groupCode());
                    if (ga != gb) {
                        return Integer.compare(ga, gb);
                    }
                    return 0; // 同组保持声明顺序（LinkedHashMap 的遍历序）
                })
                .toList();
    }

    /**
     * 校验并把入参规整为可落库的 Java 值。
     *
     * <p>拒绝而不是截断：越界/类型不符一律 400，让管理员看到明确原因，
     * 避免"填 720 小时被默默改成 720"这类假成功。
     *
     * @param key   必须已在本类声明
     * @param raw   前端传来的原始值（JSON 反序列化后的 Object）
     * @return Integer / Double / Boolean / String
     */
    public static Object normalizeAndValidate(String key, Object raw) {
        Definition def = DEFS.get(key);
        if (def == null) {
            throw BizException.invalidParam("不支持的平台参数：" + key);
        }
        if (raw == null) {
            throw BizException.invalidParam(def.label() + "不能为空");
        }
        return switch (def.type()) {
            case BOOLEAN -> {
                if (!(raw instanceof Boolean b)) {
                    throw BizException.invalidParam(def.label() + "必须是布尔值");
                }
                yield b;
            }
            case NUMBER -> normalizeNumber(def, raw);
            case ENUM -> {
                String s = String.valueOf(raw).trim();
                if (!def.options().contains(s)) {
                    throw BizException.invalidParam(def.label() + "取值只能是 " + String.join(" / ", def.options()));
                }
                yield s;
            }
            case STRING -> {
                String s = String.valueOf(raw).trim();
                if (s.length() < 1) {
                    throw BizException.invalidParam(def.label() + "不能为空");
                }
                if (s.length() > 500) {
                    throw BizException.invalidParam(def.label() + "不能超过 500 个字");
                }
                yield s;
            }
        };
    }

    private static Object normalizeNumber(Definition def, Object raw) {
        BigDecimal v;
        if (raw instanceof Number n) {
            v = new BigDecimal(n.toString());
        } else {
            try {
                v = new BigDecimal(String.valueOf(raw).trim());
            } catch (NumberFormatException e) {
                throw BizException.invalidParam(def.label() + "必须是数字");
            }
        }
        if (def.integer() && v.stripTrailingZeros().scale() > 0) {
            throw BizException.invalidParam(def.label() + "必须是整数");
        }
        if (v.compareTo(def.min()) < 0 || v.compareTo(def.max()) > 0) {
            throw BizException.invalidParam(def.label() + "应在 " + plain(def.min()) + "–" + plain(def.max()));
        }
        if (def.integer()) {
            return v.intValueExact();
        }
        // 比率类保留 4 位小数，避免 0.0600000001 这类浮点噪声落库
        BigDecimal scaled = v.setScale(4, java.math.RoundingMode.HALF_UP).stripTrailingZeros();
        return scaled.doubleValue();
    }

    private static String plain(BigDecimal v) {
        return v.stripTrailingZeros().toPlainString();
    }
}
