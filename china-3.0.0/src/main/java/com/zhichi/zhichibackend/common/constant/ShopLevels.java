package com.zhichi.zhichibackend.common.constant;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 店铺等级码表。
 *
 * <p>说明：等级码本身由 shop.level_code 落库（业务事实），这里只维护
 * 「码 → 展示文案」的映射，属于展示层字典；后续若运营需要自定义文案，
 * 应迁到字典表并由后台维护。
 */
public final class ShopLevels {

    private static final Map<String, String> TEXT = new LinkedHashMap<>();
    private static final Map<String, String> CERT = new LinkedHashMap<>();

    static {
        TEXT.put("cert", "认证匠人");
        TEXT.put("premium", "优选匠人");
        TEXT.put("master", "陶瓷大师");

        CERT.put("master", "平台认证 · 大师工作室");
        CERT.put("premium", "平台优选 · 已实名认证");
        CERT.put("cert", "平台认证 · 已实名认证");
    }

    private ShopLevels() {
    }

    /** 码 → 展示文案，用于 category 字典与店铺详情 */
    public static Map<String, String> all() {
        return Collections.unmodifiableMap(TEXT);
    }

    public static String text(String code) {
        if (code == null) {
            return "";
        }
        return TEXT.getOrDefault(code, "");
    }

    /** 认证说明，用于店铺页认证角标 */
    public static String cert(String code) {
        if (code == null) {
            return "";
        }
        return CERT.getOrDefault(code, "平台认证 · 已实名认证");
    }
}
