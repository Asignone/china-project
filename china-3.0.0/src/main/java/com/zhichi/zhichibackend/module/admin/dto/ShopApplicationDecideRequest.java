package com.zhichi.zhichibackend.module.admin.dto;

import java.util.Map;

/**
 * 入驻审批入参（T0-5）。
 *
 * <p>只接受两个字段：{@code decision}（approved / rejected）与 {@code note}（审批意见）。
 * 不接受 {@code status / reviewer / applicantUserId / shopId} 等——这些只能由服务端决定。
 *
 * <p>{@code decision} 缺省/非法值由 Service 报 400；reject 时 {@code note} 必填（见 Service）。
 */
public record ShopApplicationDecideRequest(String decision, String note) {

    public static ShopApplicationDecideRequest from(Map<String, Object> body) {
        if (body == null) {
            return new ShopApplicationDecideRequest(null, null);
        }
        return new ShopApplicationDecideRequest(
                pick(body, "decision"),
                pick(body, "note")
        );
    }

    public boolean isApprove() {
        return "approved".equals(decision);
    }

    public boolean isReject() {
        return "rejected".equals(decision);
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
