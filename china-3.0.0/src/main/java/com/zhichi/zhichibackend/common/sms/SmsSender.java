package com.zhichi.zhichibackend.common.sms;

/**
 * 短信发送端口（W5 Stage 1）。
 *
 * <p>存在意义是把「生成什么码、什么时候发」与「用哪家服务商、怎么调 API」彻底解耦：
 * 业务层只依赖本接口，服务商实现（阿里云 / 腾讯云 / …）作为独立 Bean 后续接入，
 * 替换服务商不需要改 {@code AuthService} 与 {@code AdminStepUpService} 一行代码。
 *
 * <p><b>实现方必须遵守</b>：
 * <ul>
 *   <li>发送失败抛 {@link SmsSendException}，<b>不得</b>吞掉异常返回"成功"
 *       （否则调用方会以为码已送达，用户永远收不到）；</li>
 *   <li>不得记录验证码明文、不得记录完整手机号；</li>
 *   <li>Mock 实现必须通过 {@link #deliversRealSms()} 如实声明"没有真实送达"，
 *       禁止把它伪装成已接通的通道。</li>
 * </ul>
 */
public interface SmsSender {

    /** 服务商标识，仅用于启动日志与运维排障（如 {@code mock} / {@code aliyun}）。 */
    String providerName();

    /** 是否真实送达用户手机。Mock 必须返回 {@code false}。 */
    boolean deliversRealSms();

    /**
     * 发送一条验证码短信。
     *
     * @throws SmsSendException 任何未成功送达的情形（网络、签名、模板、限流、余额）
     */
    void send(SmsMessage message) throws SmsSendException;
}
