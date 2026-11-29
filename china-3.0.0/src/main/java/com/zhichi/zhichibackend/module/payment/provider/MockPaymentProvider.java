package com.zhichi.zhichibackend.module.payment.provider;

import com.zhichi.zhichibackend.config.PaymentProperties;

/**
 * Mock 支付通道（W6-4）。
 *
 * <p><b>它不是"假支付"</b>：它不假装与任何支付机构通信，也不伪造第三方交易号；
 * 它只是把"用户点了测试支付"这个事实写进本地支付流水（{@code provider='mock'}），
 * 让 {@code unpaid → paid} 这段状态机可被真实验证。响应体固定带 {@code mock:true}，
 * 报告与前端文案均不得表述为"支付已接通"。
 *
 * <p>单一环境配置体系（W8）：本类只在 {@code PAYMENT_MOCK_ENABLED=true} 时装配；
 * 对应的 HTTP 路由也只在 mock 开启时注册（{@code @ConditionalOnProperty}）。
 */
public class MockPaymentProvider implements PaymentProvider {

    private final PaymentProperties properties;

    public MockPaymentProvider(PaymentProperties properties) {
        this.properties = properties;
    }

    @Override
    public String providerName() {
        return properties.getMockProviderName() == null || properties.getMockProviderName().isBlank()
                ? "mock" : properties.getMockProviderName();
    }

    @Override
    public boolean deliversRealPayment() {
        return false;
    }

    @Override
    public void ensureAvailable() {
        // Mock 通道在 mock 开启时恒可用（装配时就已按开关判定）
    }
}
