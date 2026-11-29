package com.zhichi.zhichibackend.common.exception;

/**
 * 业务错误码。5 位数字，前 3 位对齐 HTTP 状态语义，便于前端与日志对照。
 */
public enum ErrorCode {

    /** 参数不合法 */
    INVALID_PARAM(40001, "参数不合法", 400),
    /** 未认证：无 token / token 不可用（公开接口上的失败 token 按匿名处理，不返回本码） */
    UNAUTHORIZED(40101, "未认证或登录已过期", 401),
    /** Token 无效：结构坏 / 算法不符 / 签名错 / 缺 exp（签名错误的优先级高于过期） */
    TOKEN_INVALID(40102, "登录凭证无效，请重新登录", 401),
    /** Token 验签通过但已过期 */
    TOKEN_EXPIRED(40103, "登录已过期，请重新登录", 401),
    /** 账号被禁用或已注销 */
    ACCOUNT_DISABLED(40105, "账号已被禁用或注销", 401),
    /** 验证码错误 / 未申请 / 已使用 */
    CODE_WRONG(40002, "验证码不正确或已失效", 400),
    /** 验证码已过期 */
    CODE_EXPIRED(40004, "验证码已过期，请重新获取", 400),
    /** 验证码错误次数超限，锁定中 */
    CODE_LOCKED(40005, "验证码错误次数过多，请稍后再试", 429),
    /** 验证码申请过于频繁 */
    CODE_TOO_FREQUENT(40006, "验证码发送过于频繁，请稍后再试", 429),
    /**
     * 微信登录凭证（js_code）无效或已使用（W6-2）。
     *
     * <p>与 {@link #CODE_WRONG} 分开：前者是"短信验证码错"，后者是"微信侧拒绝了这次 code"，
     * 前端处置不同（重试失败 vs 重新拉起授权）。
     */
    WECHAT_CODE_INVALID(40003, "微信登录凭证无效，请重新授权", 400),
    /**
     * 普通业务频控（W6-2 消息发送）。42901 = HTTP 429 + 序号 01，与 {@link #CODE_TOO_FREQUENT}
     * 的语义区分开：后者只用于验证码签发，文案与配额口径都不同，不可混用。
     */
    RATE_LIMITED(42901, "操作过于频繁，请稍后再试", 429),
    /** 已认证但角色不足 */
    FORBIDDEN(40301, "无权访问该资源", 403),
    /** 管理员二次验证缺失/过期/已撤销（T0-6 step-up） */
    STEP_UP_REQUIRED(40302, "需要重新验证管理员身份", 403),
    /** 手机号不在开发登录白名单 */
    PHONE_NOT_ALLOWED(40303, "该手机号未开通开发登录权限", 403),
    /** 命中正式账号，禁止开发登录 */
    REAL_ACCOUNT_DENIED(40304, "该号码已绑定正式账号，禁止开发登录", 403),
    /** 开发登录未启用 */
    DEV_LOGIN_DISABLED(40310, "开发登录未启用", 403),
    /** 资源不存在 */
    NOT_FOUND(40401, "资源不存在", 404),
    /** 状态冲突：如一人已有 pending 申请仍重复提交（T0-4） */
    CONFLICT(40901, "当前状态不允许该操作", 409),
    /** 资源已下架 / 不可见 */
    GONE(40410, "资源已下架", 410),
    /** 短信通道发送失败（W5 Stage 1）：明确失败，不降级为成功、不回退固定码 */
    SMS_SEND_FAILED(50201, "短信发送失败，请稍后重试", 502),
    /** 短信通道不可用（未配置 / 无可用实现），与服务商侧失败区分开 */
    SMS_PROVIDER_UNAVAILABLE(50202, "短信服务暂不可用，请稍后重试", 503),
    /**
     * 微信登录通道不可用（W6-2）：未配置 appid/secret，或生产环境只剩 Mock 实现。
     *
     * <p>与 {@link #SMS_PROVIDER_UNAVAILABLE} 同一处置原则——<b>明确失败，绝不伪造登录成功</b>。
     * Mock 通道在生产会被拦在这里，而不是"返回一个假 openid"。
     */
    WECHAT_PROVIDER_UNAVAILABLE(50203, "微信登录暂不可用，请稍后重试", 503),
    /**
     * 支付通道不可用（W6-4）：未接入真实支付，或生产环境只剩 Mock 实现。
     *
     * <p>与短信/微信同一处置原则：<b>明确失败，绝不伪造支付成功</b>。
     * 真实渠道接入前，生产环境的 {@code POST /orders/{no}/mock-pay} 路由根本不存在（404），
     * 该码用于"未来真实支付入口在缺配置时的失败语义"，不用于 Mock。
     */
    PAYMENT_PROVIDER_UNAVAILABLE(50204, "支付通道暂不可用，请稍后重试", 503),
    /** 契约已占位、实现待排期（前置条件未满足，如登录鉴权） */
    NOT_IMPLEMENTED(50100, "接口尚未实现", 501),
    /** 服务端内部错误 */
    INTERNAL_ERROR(50000, "服务暂时不可用，请稍后重试", 500);

    private final int code;
    private final String defaultMessage;
    private final int httpStatus;

    ErrorCode(int code, String defaultMessage, int httpStatus) {
        this.code = code;
        this.defaultMessage = defaultMessage;
        this.httpStatus = httpStatus;
    }

    public int code() {
        return code;
    }

    public String message() {
        return defaultMessage;
    }

    public int httpStatus() {
        return httpStatus;
    }
}
