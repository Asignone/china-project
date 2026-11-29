package com.zhichi.zhichibackend.module.admin.dto;

import java.util.Map;

/**
 * 账号状态变更入参（P3 · 用户管理）。
 *
 * <p>只开放 {@code active} 与 {@code disabled} 两个目标值：
 * <ul>
 *   <li>{@code deleted}（注销）<b>不可逆</b>，且会与 {@code admin_operation_log} 的
 *       {@code ON DELETE RESTRICT} 外键纠缠，属负责人决策项，本轮不开放；</li>
 *   <li>{@code note} 进审计快照，不是必填——禁用账号的原因写在备注里即可追溯。</li>
 * </ul>
 */
public record AccountStatusRequest(String status, String note) {

    public static final int MAX_NOTE = 512;

    public static AccountStatusRequest from(Map<String, Object> body) {
        if (body == null) {
            return new AccountStatusRequest(null, null);
        }
        return new AccountStatusRequest(pick(body, "status"), pick(body, "note"));
    }

    public boolean isDisable() {
        return "disabled".equals(status);
    }

    public boolean isEnable() {
        return "active".equals(status);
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
