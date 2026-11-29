package com.zhichi.zhichibackend.module.admin.dto;

import java.util.Map;

/**
 * 商品审核入参（P3）。
 *
 * <p>只接受两个字段：{@code decision} 与 {@code note}（驳回原因 / 审核备注）。
 * <b>不接受</b> {@code status / shopId / productNo / actorUserId}——这些只能由服务端决定，
 * 传了也不会被读取（白名单之外一律忽略，不静默生效）。
 *
 * <p>{@code decision} 取值：
 * <ul>
 *   <li>{@code approve}（兼容 {@code approved}）→ {@code pending → on_sale}</li>
 *   <li>{@code reject}（兼容 {@code rejected}）→ {@code pending → rejected}，<b>note 必填</b></li>
 * </ul>
 * 兼容两种写法是因为入驻审批（T0-5）用的是 {@code approved/rejected}，前端容易串；
 * 服务端同时接受，避免因一个过去分词差异导致"点了通过却没生效"。
 */
public record ProductAuditRequest(String decision, String note) {

    /** 驳回原因上限，与 {@code product_review_status_log.note VARCHAR(512)} 对齐。 */
    public static final int MAX_NOTE = 512;

    public static ProductAuditRequest from(Map<String, Object> body) {
        if (body == null) {
            return new ProductAuditRequest(null, null);
        }
        return new ProductAuditRequest(pick(body, "decision"), pick(body, "note"));
    }

    public boolean isApprove() {
        return "approve".equals(decision) || "approved".equals(decision);
    }

    public boolean isReject() {
        return "reject".equals(decision) || "rejected".equals(decision);
    }

    /** 是否是一个已知的决策值（用于区分"没传"与"传错"）。 */
    public boolean isKnown() {
        return isApprove() || isReject();
    }

    private static String pick(Map<String, Object> body, String key) {
        Object v = body.get(key);
        if (v == null) {
            return null;
        }
        String s = String.valueOf(v).trim();
        return s.isEmpty() ? null : s;
    }
}
