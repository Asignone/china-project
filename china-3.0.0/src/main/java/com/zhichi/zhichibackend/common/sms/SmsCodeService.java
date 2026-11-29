package com.zhichi.zhichibackend.common.sms;

import com.zhichi.zhichibackend.common.audit.SecurityEventLogger;
import com.zhichi.zhichibackend.common.exception.BizException;
import com.zhichi.zhichibackend.common.security.PhoneHasher;
import com.zhichi.zhichibackend.module.auth.store.VerificationCodeStore;
import org.springframework.stereotype.Service;

/**
 * 验证码签发编排（W5 Stage 1）。
 *
 * <p>把"生成/取码 → 落库 → 走通道 → 留痕"这段四步流程收敛成唯一入口，
 * 登录与 step-up 都调它，只是传入不同的 {@link SmsScene} 与可选的开发固定码。
 * 这样两个场景不会各自演化出不同的失败语义。
 *
 * <p><b>固定码与随机码的分工</b>：
 * {@code devFixedCode} 非空时走开发固定码（由调用方按配置开关判定并传入），
 * 为空时生成 {@link SmsCodeGenerator} 的随机码并通过 {@link SmsRouter} 下发。
 *
 * <p>单一环境配置体系（W8）：不再区分 dev/test/prod。验证码是否回显，
 * 只看"是否真的通过短信送达"——Mock 通道不真实送达，故回显；接真实短信后不回显。
 *
 * <p><b>失败处置</b>：通道发送失败时把刚写入的验证码作废，避免"用户没收到码，却因冷却期
 * 60 秒内不能重发"的死锁；但频控计数<b>不</b>回滚——失败尝试同样要计入配额，
 * 否则服务商故障期间会被无上限重试打爆。
 */
@Service
public class SmsCodeService {

    private final VerificationCodeStore codeStore;
    private final PhoneHasher phoneHasher;
    private final SmsCodeGenerator generator;
    private final SmsRouter smsRouter;
    private final SecurityEventLogger securityEvents;

    public SmsCodeService(VerificationCodeStore codeStore,
                          PhoneHasher phoneHasher,
                          SmsCodeGenerator generator,
                          SmsRouter smsRouter,
                          SecurityEventLogger securityEvents) {
        this.codeStore = codeStore;
        this.phoneHasher = phoneHasher;
        this.generator = generator;
        this.smsRouter = smsRouter;
        this.securityEvents = securityEvents;
    }

    /**
     * 签发结果。
     *
     * @param code             本次验证码明文（<b>只允许在未真实送达时回显</b>）
     * @param echoableForDev   是否可以在响应里回显（未真实送达时才是 true）
     */
    public record Issued(String code, boolean echoableForDev) {
    }

    /**
     * 签发并（必要时）发送验证码。
     *
     * @param scene         业务场景，决定存库 key 前缀与短信模板
     * @param phone         已规范化的 11 位手机号
     * @param clientIp      请求方 IP，用于频控与留痕
     * @param devFixedCode  开发固定码；为 {@code null}/空白表示走真实通道（本轮为 Mock）
     * @throws BizException 频控（40006/40005）、发送失败（50201）
     */
    public Issued issue(SmsScene scene, String phone, String clientIp, String devFixedCode) {
        boolean viaSms = devFixedCode == null || devFixedCode.isBlank();
        String code = viaSms ? generator.generate() : devFixedCode;
        String phoneHash = phoneHasher.hash(phone);

        try {
            codeStore.issue(scene.code(), phoneHash, clientIp, code);
        } catch (BizException e) {
            securityEvents.codeRateLimited(scene, phone, clientIp, e.getErrorCode());
            throw e;
        }

        if (viaSms) {
            try {
                smsRouter.send(scene, phone, code);
            } catch (BizException e) {
                // 用户没收到码：作废本次 challenge，避免冷却期内无法重发；频控计数保留
                codeStore.discard(scene.code(), phoneHash);
                securityEvents.codeSendFailed(scene, phone, clientIp);
                throw e;
            }
            securityEvents.codeSent(scene, phone, clientIp, true);
        } else {
            securityEvents.codeSent(scene, phone, clientIp, false);
        }

        return new Issued(code, !viaSms || !smsRouter.deliversRealSms());
    }
}
