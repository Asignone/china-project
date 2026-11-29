package com.zhichi.zhichibackend.common.audit;

/**
 * 审计写入失败异常（T0-7）。
 *
 * <p>只在 {@link AdminOperationLogger#logRequired} 路径抛出：关键动作绝不允许「业务成功但无审计」，
 * 故底层 {@code insert} 失败时包装此异常向上传播，由调用方事务回滚。{@code logBestEffort}
 * 捕获的是 {@link RuntimeException}，不会让本异常逃逸到业务层。
 */
public class AuditWriteException extends RuntimeException {

    private final String action;
    private final String targetType;
    private final String targetId;

    public AuditWriteException(String action, String targetType, String targetId, Throwable cause) {
        super("审计写入失败：" + action + " " + targetType + ":" + targetId, cause);
        this.action = action;
        this.targetType = targetType;
        this.targetId = targetId;
    }

    public String getAction() {
        return action;
    }

    public String getTargetType() {
        return targetType;
    }

    public String getTargetId() {
        return targetId;
    }
}
