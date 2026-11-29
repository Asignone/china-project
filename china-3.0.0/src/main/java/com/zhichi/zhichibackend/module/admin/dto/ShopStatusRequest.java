package com.zhichi.zhichibackend.module.admin.dto;

import java.util.Map;

/**
 * 店铺状态变更入参（P3 · 店铺与匠人审核）。
 *
 * <p>本轮只开放两个目标状态，且各有唯一来源状态（见 {@code ShopAuditService}）：
 * <pre>
 *   pending   → active      审核通过（action=approve）
 *   suspended → active      恢复经营（action=resume）
 *   active    → suspended   暂停经营（action=suspend）
 * </pre>
 *
 * <p><b>不开放 {@code closed}</b>：{@code shop_audit_log.action} 的列注释只允许
 * {@code approve / reject / suspend / resume / annual_review}，没有"关店"这一动作码。
 * 关店涉及"店铺作品是否同时下架""店主是否保留 artisan 角色"等业务规则，属负责人决策项，
 * 不在本轮自行新增枚举值。传 {@code closed} 会得到 400 并说明原因。
 */
public record ShopStatusRequest(String to, String note) {

    public static ShopStatusRequest from(Map<String, Object> body) {
        if (body == null) {
            return new ShopStatusRequest(null, null);
        }
        return new ShopStatusRequest(pick(body, "to"), pick(body, "note"));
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
