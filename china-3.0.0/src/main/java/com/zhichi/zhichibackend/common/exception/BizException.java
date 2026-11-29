package com.zhichi.zhichibackend.common.exception;

/**
 * 业务异常。由全局异常处理器转成统一响应体。
 */
public class BizException extends RuntimeException {

    private final ErrorCode errorCode;

    /** 可选业务数据（如限流的 retryAfter），默认 null；为空时响应 data 仍为 null */
    private final Object data;

    public BizException(ErrorCode errorCode) {
        this(errorCode, errorCode.message(), null);
    }

    public BizException(ErrorCode errorCode, String message) {
        this(errorCode, message, null);
    }

    public BizException(ErrorCode errorCode, String message, Object data) {
        super(message);
        this.errorCode = errorCode;
        this.data = data;
    }

    /** 需要回带结构化数据（如 retryAfter）时使用 */
    public static BizException withData(ErrorCode errorCode, String message, Object data) {
        return new BizException(errorCode, message, data);
    }

    public ErrorCode getErrorCode() {
        return errorCode;
    }

    public Object getData() {
        return data;
    }

    public static BizException notFound(String what) {
        return new BizException(ErrorCode.NOT_FOUND, what + "不存在");
    }

    public static BizException invalidParam(String message) {
        return new BizException(ErrorCode.INVALID_PARAM, message);
    }

    /**
     * 契约已占位但实现待排期。
     *
     * <p>用于「路由已按前端契约注册、但前置能力未就绪」的接口，例如依赖登录态的
     * 购物车 / 订单。返回 501 + 50100，让前端拿到明确信号而不是 404。
     *
     * @param feature      业务名，如「购物车」
     * @param prerequisite 前置条件，如「用户登录鉴权」
     */
    public static BizException notImplemented(String feature, String prerequisite) {
        return new BizException(ErrorCode.NOT_IMPLEMENTED,
                feature + "接口尚未实现（前置：" + prerequisite + "）");
    }
}
