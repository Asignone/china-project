package com.zhichi.zhichibackend.common.sms;

/**
 * 短信业务场景（W5 Stage 1）。
 *
 * <p><b>为什么必须是枚举而不是散落的字符串</b>：登录验证码与管理员二次验证是两条独立的
 * 安全链路，一旦共用同一个 scene，就会出现「登录码拿去提权」或「step-up 码被登录消费」
 * 这类越权路径。scene 同时作为 {@code VerificationCodeStore} 的 key 前缀，
 * 与短信模板一一对应，服务商接入时按 scene 选模板，不做运行期推断。
 *
 * <p>{@link #code()} 的取值与 {@code VerificationCodeStore.SCENE_*} 完全一致，
 * 不得另起别名（两套拼写必然漂移）。
 */
public enum SmsScene {

    /** 用户登录（C 端小程序 / 管理后台登录页共用）。 */
    LOGIN("login", "登录验证码"),

    /** 管理员 Step-up 二次验证。与登录码互不消费。 */
    ADMIN_STEP_UP("admin_step_up", "管理员二次验证");

    private final String code;
    private final String label;

    SmsScene(String code, String label) {
        this.code = code;
        this.label = label;
    }

    /** 存库/限流用的场景码（与 {@code VerificationCodeStore} 的 key 前缀一致）。 */
    public String code() {
        return code;
    }

    /** 仅用于日志与运维文案，不参与任何判定。 */
    public String label() {
        return label;
    }
}
