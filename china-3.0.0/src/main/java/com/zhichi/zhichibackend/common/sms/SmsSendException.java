package com.zhichi.zhichibackend.common.sms;

/**
 * 短信发送失败（W5 Stage 1）。
 *
 * <p>只承载"哪家服务商、哪个场景、什么原因类别"三项排障信息，
 * <b>不携带验证码，也不携带完整手机号</b>——异常会被上层写进日志与告警，
 * 一旦混入凭据就等于把验证码打进了日志系统。
 */
public class SmsSendException extends RuntimeException {

    private final String provider;
    private final SmsScene scene;

    public SmsSendException(String provider, SmsScene scene, String reason, Throwable cause) {
        super("短信发送失败 provider=" + provider + " scene="
                + (scene == null ? "unknown" : scene.code()) + " reason=" + reason, cause);
        this.provider = provider;
        this.scene = scene;
    }

    public String provider() {
        return provider;
    }

    public SmsScene scene() {
        return scene;
    }
}
