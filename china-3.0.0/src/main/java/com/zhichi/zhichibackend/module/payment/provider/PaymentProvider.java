package com.zhichi.zhichibackend.module.payment.provider;

/**
 * 支付通道抽象（W6-4）。
 *
 * <p><b>本批的边界</b>：只定义"能不能收钱"这一层，并给出 Mock 与"未接通"两种实现。
 * 真实支付（下单取支付参数、回调验签、查单、退款、对账）<b>不在本批</b>（D-07 渠道未定），
 * 但接口形状留在这里，接入时只需新增一个实现，不改造订单域。
 *
 * <p><b>为什么需要 {@link #deliversRealPayment()}</b>：与短信/微信同一套判据——
 * 业务层必须能回答"这笔是真的收到钱了吗"。Mock 恒为 false，
 * 任何"生产环境 + 非真实通道"的组合都必须被拦成失败，而不是返回成功。
 */
public interface PaymentProvider {

    /** 通道名（写入 {@code payment_transaction.provider}）：{@code mock} / {@code wechat} 等。 */
    String providerName();

    /** 该通道是否真实收款。Mock 恒为 false。 */
    boolean deliversRealPayment();

    /**
     * 通道可用性断言：不可用时抛 {@code PAYMENT_PROVIDER_UNAVAILABLE}(503/50204)。
     *
     * <p>由业务层在<b>发起支付前</b>调用，避免"先写库再发现通道不可用"的半截状态。
     */
    void ensureAvailable();
}
