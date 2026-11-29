package com.zhichi.zhichibackend.common.sms;

import com.zhichi.zhichibackend.common.exception.BizException;
import com.zhichi.zhichibackend.common.exception.ErrorCode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * 短信发送出口（W5 Stage 1）：业务层唯一允许调用的发送入口。
 *
 * <p>把发送流程收敛在一处，避免两个调用方各写一份失败语义：
 * <ol>
 *   <li>把底层 {@link SmsSendException} 统一映射为 {@link ErrorCode#SMS_SEND_FAILED}；</li>
 *   <li>记录失败日志（只有服务商、场景、原因类别，没有验证码与完整号码）；</li>
 *   <li>暴露 {@link #deliversRealSms()}，让上层能如实判断"是否真的发出去了"。</li>
 * </ol>
 *
 * <p>单一环境配置体系（W8）：不再区分 dev/test/prod，因此不再有"生产拦截非真实通道"
 * 这一层——通道是否真实送达由 {@link SmsSender#deliversRealSms()} 自述，调用方据此决定
 * 是否回显验证码、是否如实对外文案。接真实短信服务商时改 {@code SMS_PROVIDER} 配置值即可。
 *
 * <p><b>失败绝不降级为成功</b>：不会"发失败就静默返回 OK"，也不会回退到固定码。
 */
@Component
public class SmsRouter {

    private static final Logger log = LoggerFactory.getLogger(SmsRouter.class);

    private final SmsSender sender;

    public SmsRouter(SmsSender sender) {
        this.sender = sender;
    }

    /**
     * 发送验证码短信。
     *
     * @throws BizException {@link ErrorCode#SMS_SEND_FAILED}（502）通道侧发送失败
     */
    public void send(SmsScene scene, String phone, String code) {
        try {
            sender.send(new SmsMessage(phone, code, scene));
        } catch (SmsSendException e) {
            log.error("短信发送失败 scene={} provider={} reason={}",
                    scene.code(), sender.providerName(), e.getMessage());
            throw new BizException(ErrorCode.SMS_SEND_FAILED);
        }
    }

    /** 当前通道是否真实送达（mock=false）。用于决定能否回显 devCode 与对外文案。 */
    public boolean deliversRealSms() {
        return sender.deliversRealSms();
    }

    public String providerName() {
        return sender.providerName();
    }
}
