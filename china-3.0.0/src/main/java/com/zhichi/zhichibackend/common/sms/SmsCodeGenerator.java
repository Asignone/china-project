package com.zhichi.zhichibackend.common.sms;

import org.springframework.stereotype.Component;

import java.security.SecureRandom;

/**
 * 生产验证码生成器（W5 Stage 1）。
 *
 * <p>契约：固定 6 位十进制（含前导零，如 {@code 000123}），取值范围 {@code 000000–999999}。
 *
 * <p><b>为什么必须 SecureRandom</b>：{@code java.util.Random} 是可预测的线性同余序列，
 * 攻击者拿到若干个历史验证码即可推算后续值；验证码是登录凭据，属于密码学场景。
 *
 * <p><b>为什么保留前导零</b>：接口与前端都按"6 位字符串"校验（{@code \d{6}}），
 * 若用 {@code Integer} 生成会丢零变成 5 位，导致合法码被判"格式不正确"。
 */
@Component
public class SmsCodeGenerator {

    /** 6 位十进制上限（不含）。 */
    private static final int BOUND = 1_000_000;

    private static final String FORMAT = "%06d";

    private final SecureRandom random;

    public SmsCodeGenerator() {
        this(new SecureRandom());
    }

    /** 包级可见：仅供单测注入确定性随机源，验证格式与边界。 */
    SmsCodeGenerator(SecureRandom random) {
        this.random = random;
    }

    /** 生成 6 位验证码（含前导零）。 */
    public String generate() {
        return String.format(FORMAT, random.nextInt(BOUND));
    }
}
