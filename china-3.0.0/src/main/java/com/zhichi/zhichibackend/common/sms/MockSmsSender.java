package com.zhichi.zhichibackend.common.sms;

import com.zhichi.zhichibackend.common.security.PhoneNormalizer;
import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/**
 * Mock 短信通道（W5 Stage 1，<b>本轮唯一实现</b>）。
 *
 * <p>职责边界必须说清楚：它<b>不发送任何短信</b>，只把"本该发出去的场景"记录下来，
 * 让登录 / step-up 的完整链路可以在没有服务商的情况下被验证。
 * 因此它永远返回 {@link #deliversRealSms()} = {@code false}。
 *
 * <p><b>为什么日志里没有验证码</b>：验证码属于凭据，任何日志系统都不该承载它。
 * 开发环境需要拿到码时，走的是接口响应里的 {@code devCode}（由 Mock 通道 + dev 登录开关共同决定，
 * W8 下不区分 prod），不通过日志旁路泄露。
 */
@Component
@ConditionalOnProperty(name = "zhichi.sms.provider", havingValue = "mock", matchIfMissing = true)
public class MockSmsSender implements SmsSender {

    private static final Logger log = LoggerFactory.getLogger(MockSmsSender.class);

    @PostConstruct
    void warnOnStartup() {
        log.warn("短信通道 = MOCK：验证码不会真实送达手机，仅用于开发/联调；"
                + "不得据此宣称生产短信已接通");
    }

    @Override
    public String providerName() {
        return "mock";
    }

    @Override
    public boolean deliversRealSms() {
        return false;
    }

    @Override
    public void send(SmsMessage message) {
        // 刻意不打印 code，也不打印完整号码
        log.info("【MOCK 短信·未真实发送】scene={} phoneMask={}",
                message.scene().code(), PhoneNormalizer.mask(message.phone()));
    }
}
