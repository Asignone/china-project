package com.zhichi.zhichibackend.config;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * 支付通道配置（W6-4，{@code zhichi.payment.*}）。
 *
 * <p><b>本批只交付 Mock 通道与"真实通道未接通"的失败语义</b>：
 * <ul>
 *   <li>{@code mock-enabled=true} → 装配 {@code MockPaymentProvider}，对应路由
 *       {@code POST /orders/{no}/mock-pay} 也仅在此时注册（{@code @ConditionalOnProperty}）；</li>
 *   <li>{@code mock-enabled=false} → 装配不可用实现，任何调用返回 {@code 503/50204}，
 *       <b>绝不</b>假装支付成功。</li>
 * </ul>
 *
 * <p>单一环境配置体系（W8）：是否允许 Mock 支付只看 {@code PAYMENT_MOCK_ENABLED} 开关，
 * 不再区分 dev/test/prod。本类不含任何商户号/证书/密钥：真实支付 SDK 与验签不在本批范围（D-07 渠道未定）。
 */
@Getter
@Setter
@Component
@ConfigurationProperties(prefix = "zhichi.payment")
public class PaymentProperties {

    /** 是否允许 Mock 支付（由 {@code PAYMENT_MOCK_ENABLED} 开关决定，无环境维度）。 */
    private boolean mockEnabled = false;

    /** Mock 支付写入 {@code payment_transaction.provider} 的通道名（固定 mock，可读性用）。 */
    private String mockProviderName = "mock";
}
