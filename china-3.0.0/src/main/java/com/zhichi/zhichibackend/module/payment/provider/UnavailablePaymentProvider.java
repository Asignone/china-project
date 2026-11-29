package com.zhichi.zhichibackend.module.payment.provider;

import com.zhichi.zhichibackend.common.exception.BizException;
import com.zhichi.zhichibackend.common.exception.ErrorCode;

/**
 * 未接通支付通道的兜底实现（W6-4）。
 *
 * <p>存在意义：让"没有支付渠道"的部署照常启动，但任何发起支付的动作都明确
 * {@code 503/50204}。相比"装配 Mock 顶着"，这样不会出现任何一次假的支付成功。
 *
 * <p>真实渠道接入时替换本实现即可，业务层（{@code PaymentService}）不需要改。
 */
public class UnavailablePaymentProvider implements PaymentProvider {

    private final String reason;

    public UnavailablePaymentProvider(String reason) {
        this.reason = reason == null ? "" : reason;
    }

    @Override
    public String providerName() {
        return "unavailable";
    }

    @Override
    public boolean deliversRealPayment() {
        return false;
    }

    @Override
    public void ensureAvailable() {
        throw new BizException(ErrorCode.PAYMENT_PROVIDER_UNAVAILABLE,
                "支付通道未接通（" + reason + "）");
    }
}
