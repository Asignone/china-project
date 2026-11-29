package com.zhichi.zhichibackend.module.media.service;

/**
 * 媒体对象 key 的安全规则（纯函数，无状态）。
 *
 * <p>存在理由：{@code GET /media/**} 的 key 来自 URL，{@code PATCH} 里的 key 来自请求体，
 * 两处都必须先过同一套规则，否则任何一个入口都能把读写带到存储根目录之外。
 * 把规则集中在这里，保证"读"与"写/绑定"口径一致。
 */
public final class MediaKeyRules {

    /** 与 {@code media_object.object_key} / {@code shop_profile_media.object_key} 的列宽一致。 */
    public static final int MAX_KEY_LENGTH = 512;

    private MediaKeyRules() {
    }

    /** 历史数据里的完整外链（unsplash 等）：原样兼容，不做本地化改写。 */
    public static boolean isExternalUrl(String value) {
        if (value == null) {
            return false;
        }
        String v = value.trim().toLowerCase();
        return v.startsWith("http://") || v.startsWith("https://");
    }

    /** 已是站内绝对路径（以 / 开头）：视为原样可用，不允许再拼存储根。 */
    public static boolean isRootRelative(String value) {
        return value != null && value.startsWith("/") && !value.startsWith("//");
    }

    /**
     * 是否是可安全落盘的相对 key。
     *
     * <p>拒绝：空值、超长、绝对路径、反斜杠、盘符（{@code :}）、{@code ..} 段、空段（{@code //}）、
     * 以及 {@code #} / {@code ?} 等会改变 URL 语义的字符。
     */
    public static boolean isSafeRelativeKey(String value) {
        if (value == null) {
            return false;
        }
        String key = value.trim();
        if (key.isEmpty() || key.length() > MAX_KEY_LENGTH) {
            return false;
        }
        if (key.startsWith("/") || key.endsWith("/")) {
            return false;
        }
        if (key.indexOf('\\') >= 0 || key.indexOf(':') >= 0
                || key.indexOf('#') >= 0 || key.indexOf('?') >= 0) {
            return false;
        }
        if (key.contains("//")) {
            return false;
        }
        String[] segments = key.split("/", -1);
        for (String segment : segments) {
            if (segment.isEmpty() || ".".equals(segment) || "..".equals(segment)) {
                return false;
            }
            for (int i = 0; i < segment.length(); i++) {
                char c = segment.charAt(i);
                boolean ok = (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z')
                        || (c >= '0' && c <= '9') || c == '-' || c == '_' || c == '.';
                if (!ok) {
                    return false;
                }
            }
        }
        return true;
    }

    /** 展示用：取 key 的最后一段（日志/错误信息里避免回显完整路径）。 */
    public static String fileName(String key) {
        if (key == null || key.isEmpty()) {
            return "";
        }
        int idx = key.lastIndexOf('/');
        return idx < 0 ? key : key.substring(idx + 1);
    }
}
