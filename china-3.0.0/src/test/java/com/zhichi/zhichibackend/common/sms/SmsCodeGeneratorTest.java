package com.zhichi.zhichibackend.common.sms;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.security.SecureRandom;
import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@link SmsCodeGenerator} 单测（W5 Stage 1 / S1-2）。
 *
 * <p>验证码是登录凭据，因此这里断言的不是"能生成"，而是三个容易出事的细节：
 * <ol>
 *   <li><b>必须是 6 位字符串</b>：接口与前端都按 {@code \d{6}} 校验，用 int 拼串会丢前导零；</li>
 *   <li><b>前导零必须保留</b>：{@code 000123} 是合法码，不能变成 {@code 123}；</li>
 *   <li><b>不能退化为常量</b>：至少要在足够多的样本里出现多个不同值
 *       （固定码曾把"生产验证码"变成公开后门，这条是防回归）。</li>
 * </ol>
 */
class SmsCodeGeneratorTest {

    @Test
    @DisplayName("① 生成结果恒为 6 位数字（含前导零场景）")
    void alwaysSixDigits() {
        SmsCodeGenerator generator = new SmsCodeGenerator();

        for (int i = 0; i < 2000; i++) {
            String code = generator.generate();
            assertTrue(code.matches("\\d{6}"), "必须是 6 位数字，实际=" + code);
        }
    }

    @Test
    @DisplayName("② 随机源返回个位数时保留前导零（000005 而不是 5）")
    void preservesLeadingZeros() {
        SmsCodeGenerator generator = new SmsCodeGenerator(new SecureRandom() {
            @Override
            public int nextInt(int bound) {
                return 5;
            }
        });

        assertEquals("000005", generator.generate());
    }

    @Test
    @DisplayName("③ 上界闭区间：999999 也能生成且不越界")
    void handlesUpperBound() {
        SmsCodeGenerator generator = new SmsCodeGenerator(new SecureRandom() {
            @Override
            public int nextInt(int bound) {
                return bound - 1;
            }
        });

        assertEquals("999999", generator.generate());
    }

    @Test
    @DisplayName("④ 不是常量：500 次至少出现 100 个不同值")
    void isNotConstant() {
        SmsCodeGenerator generator = new SmsCodeGenerator();
        Set<String> seen = new HashSet<>();
        for (int i = 0; i < 500; i++) {
            seen.add(generator.generate());
        }
        assertTrue(seen.size() > 100, "随机性异常，仅出现 " + seen.size() + " 个不同值");
    }
}
