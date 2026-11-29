package com.zhichi.zhichibackend.config;

import com.zhichi.zhichibackend.module.payment.provider.MockPaymentProvider;
import com.zhichi.zhichibackend.module.payment.provider.PaymentProvider;
import com.zhichi.zhichibackend.module.payment.provider.UnavailablePaymentProvider;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * 支付通道装配（W6-4）。
 *
 * <table border="1">
 *   <tr><th>条件</th><th>装配</th><th>效果</th></tr>
 *   <tr><td>{@code mock-enabled=true}</td><td>{@link MockPaymentProvider}</td>
 *       <td>{@code /orders/{no}/mock-pay} 可用（该路由也只在 mock 开启时注册）</td></tr>
 *   <tr><td>{@code mock-enabled=false}</td><td>{@link UnavailablePaymentProvider}</td>
 *       <td>任何支付动作 {@code 503/50204}，绝不伪造成功</td></tr>
 * </table>
 *
 * <p>单一环境配置体系（W8）：不再区分 dev/test/prod。Mock 支付是否可用，
 * 完全由 {@code PAYMENT_MOCK_ENABLED} 一个开关决定——本地开发置 true，部署到客户置 false。
 */
@Configuration
public class PaymentConfig {

    private static final Logger log = LoggerFactory.getLogger(PaymentConfig.class);

    @Bean
    public PaymentProvider paymentProvider(PaymentProperties properties) {
        if (properties.isMockEnabled()) {
            log.warn("支付通道：mock —— 写入 provider=mock，不代表真实收款");
            return new MockPaymentProvider(properties);
        }
        log.info("支付通道：unavailable —— 未开启 mock，且真实支付未接入");
        return new UnavailablePaymentProvider("未开启 mock 且真实支付未接入");
    }
}
