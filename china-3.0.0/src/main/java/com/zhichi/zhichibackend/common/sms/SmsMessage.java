package com.zhichi.zhichibackend.common.sms;

/**
 * 一条待发送的短信（W5 Stage 1）。
 *
 * <p>{@code code} 是明文验证码，<b>只允许在内存中短暂存在</b>：
 * 不得进入日志、不得写入审计、不得出现在异常 message 里。
 * {@link #toString()} 被显式覆写为脱敏形态，防止有人顺手把整个对象打进日志。
 */
public record SmsMessage(String phone, String code, SmsScene scene) {

    public SmsMessage {
        if (phone == null || phone.isBlank()) {
            throw new IllegalArgumentException("短信接收号码不能为空");
        }
        if (code == null || code.isBlank()) {
            throw new IllegalArgumentException("短信验证码不能为空");
        }
        if (scene == null) {
            throw new IllegalArgumentException("短信场景不能为空");
        }
    }

    /** 脱敏输出：号码掩码、验证码整体隐去。 */
    @Override
    public String toString() {
        String masked = phone.length() >= 7
                ? phone.substring(0, 3) + "****" + phone.substring(phone.length() - 4)
                : "****";
        return "SmsMessage[scene=" + scene.code() + ", phone=" + masked + ", code=******]";
    }
}
