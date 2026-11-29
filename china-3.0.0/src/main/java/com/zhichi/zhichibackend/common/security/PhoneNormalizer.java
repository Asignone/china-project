package com.zhichi.zhichibackend.common.security;

import java.util.regex.Pattern;

/**
 * 手机号规范化（技术方案 V2.1.1 §8.1）。顺序不可调换：
 *
 * <pre>
 * ① 去首尾空白 → ② 剥离分隔符 → ③ 识别并剥离国家区号（先于长度校验）
 * → ④ 校验 11 位 1[3-9]\d{9} → ⑤ 得到唯一规范形
 * </pre>
 *
 * <p>顺序为什么不能反：先校验长度会把 {@code +86 …} / {@code 0086…} / {@code 86…} 三种合法输入
 * 误判为长度错误；先剥区号再清分隔符，会把 {@code +86 138…} 里的空格留在区号内导致匹配失败。
 *
 * <p>本类只做纯函数转换，<b>不抛业务异常</b>：非法输入返回 {@code null}，
 * 由调用方决定错误码（登录/发码统一 400/40001）。这样 StartupGuard 也能复用同一套规则。
 */
public final class PhoneNormalizer {

    /** 分隔符：空格、制表、全角空格、连字符、点、半角/全角括号 */
    private static final Pattern SEPARATORS = Pattern.compile("[\\s\\u3000\\-.(（)）]");

    /** 国内手机号：11 位，1 开头，第二位 3–9 */
    private static final Pattern DOMESTIC_MOBILE = Pattern.compile("^1[3-9]\\d{9}$");

    private PhoneNormalizer() {
    }

    /**
     * @return 11 位规范号码；无法识别（含非 +86/0086 的境外号码、含字母、长度不符）返回 {@code null}
     */
    public static String normalize(String raw) {
        if (raw == null) {
            return null;
        }
        String s = raw.trim();
        if (s.isEmpty()) {
            return null;
        }
        s = SEPARATORS.matcher(s).replaceAll("");

        // ③ 国家区号：必须在长度校验之前
        if (s.startsWith("+")) {
            if (!s.startsWith("+86")) {
                return null;                     // P1 只支持中国大陆
            }
            s = s.substring(3);
        } else if (s.startsWith("00")) {
            if (!s.startsWith("0086")) {
                return null;
            }
            s = s.substring(4);
        } else if (s.startsWith("86") && s.length() == 13) {
            s = s.substring(2);
        }

        // ④ 统一为 11 位国内号码
        return DOMESTIC_MOBILE.matcher(s).matches() ? s : null;
    }

    public static boolean isValid(String raw) {
        return normalize(raw) != null;
    }

    /** 展示用掩码：138****0001；入参必须是已规范化的 11 位号码。 */
    public static String mask(String normalized11) {
        if (normalized11 == null || normalized11.length() != 11) {
            return "";
        }
        return normalized11.substring(0, 3) + "****" + normalized11.substring(7);
    }
}
