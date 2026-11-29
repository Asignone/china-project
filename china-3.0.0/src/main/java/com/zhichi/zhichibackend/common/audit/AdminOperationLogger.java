package com.zhichi.zhichibackend.common.audit;

import com.zhichi.zhichibackend.common.auth.Identity;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 后台操作审计写入器（T0-7，仅基础设施，<b>不在本任务接入任何业务</b>）。
 *
 * <p>两条契约（§5.6，语义固定，不得互换）：
 * <ul>
 *   <li>{@link #logRequired} —— 关键动作：与业务<b>同事务</b>，写失败抛异常 → 业务回滚。
 *       绝不允许出现「业务成功但无审计」。</li>
 *   <li>{@link #logBestEffort} —— 非关键动作：失败仅记 error 日志 + 计数，不影响业务。</li>
 * </ul>
 *
 * <p>两者共用同一个底层 {@code insert}，区别只在<b>失败处置</b>，因此单测只需桩掉
 * {@link AdminAuditMapper} 即可验证传播/不传播语义，无需连库。
 *
 * <p>脱敏规则（§5.5 / §6.9.7）：{@code beforeJson}/{@code afterJson} 在<b>本类内</b>统一掩码后
 * 才交给 mapper，手机号 / HMAC / 地址一律不落明文。见 {@link #maskSensitive(Map)}。
 */
@Component
public class AdminOperationLogger {

    private static final Logger log = LoggerFactory.getLogger(AdminOperationLogger.class);

    private final AdminAuditMapper auditMapper;
    private final Identity identity;

    /** best-effort 失败累计（§5.6「失败仅 error 日志 + 计数」中的计数）。 */
    private final AtomicLong bestEffortFailures = new AtomicLong();

    public AdminOperationLogger(AdminAuditMapper auditMapper, Identity identity) {
        this.auditMapper = auditMapper;
        this.identity = identity;
    }

    /**
     * 关键动作审计：与业务同事务，写失败抛异常（由调用方事务回滚）。
     *
     * @param action     动作码，如 {@code application.decide}、{@code artisan.grant}
     * @param targetType 对象类型，如 {@code shop_application}、{@code user_role}
     * @param targetId   对象标识（优先业务编号）
     * @param before     变更前快照（可 null），键值会被脱敏
     * @param after      变更后快照（可 null），键值会被脱敏
     * @throws AuditWriteException 底层写失败时抛出，不得吞掉
     */
    public void logRequired(String action, String targetType, String targetId,
                            Map<String, Object> before, Map<String, Object> after) {
        write(action, targetType, targetId, before, after);
    }

    /**
     * 非关键动作审计：失败仅 error 日志 + 计数，不向上抛。
     */
    public void logBestEffort(String action, String targetType, String targetId,
                              Map<String, Object> before, Map<String, Object> after) {
        try {
            write(action, targetType, targetId, before, after);
        } catch (RuntimeException e) {
            bestEffortFailures.incrementAndGet();
            log.error("审计写入失败（best-effort，不影响业务）：action={} target={}:{}",
                    action, targetType, targetId, e);
        }
    }

    /** 累计的 best-effort 失败次数（供监控/测试断言）。 */
    public long bestEffortFailureCount() {
        return bestEffortFailures.get();
    }

    private void write(String action, String targetType, String targetId,
                       Map<String, Object> before, Map<String, Object> after) {
        AdminAuditMapper.AuditRow row = new AdminAuditMapper.AuditRow();
        row.setActorUserId(identity.id());
        row.setAction(action);
        row.setTargetType(targetType);
        row.setTargetId(targetId == null ? "" : targetId);
        row.setBeforeJson(maskSensitive(before));
        row.setAfterJson(maskSensitive(after));
        row.setIp("");
        row.setUa("");
        try {
            auditMapper.insert(row);
        } catch (RuntimeException e) {
            throw new AuditWriteException(action, targetType, targetId, e);
        }
    }

    /**
     * 脱敏：把 Map 序列化为 JSON 文本前，对敏感字段做掩码。
     *
     * <p>规则：
     * <ul>
     *   <li>键名含 {@code phone}/{@code mobile}/{@code tel} → 按 11 位手机号掩码（{@code 138****0001}）；</li>
     *   <li>键名含 {@code hash}/{@code hmac}/{@code identityKey} → 整值替换为 {@code [REDACTED]}；</li>
     *   <li>键名含 {@code address}/{@code addr} → 只留前 6 字 + {@code …}（地址脱敏，不落全量明文）；</li>
     *   <li>其余字段原样保留。</li>
     * </ul>
     *
     * <p>这里用<b>手工拼接</b>而非 JSON 库，是为了避免为基础设施额外引入序列化依赖，
     * 且键名基于调用方传入的可控字段名，不解析任意 JSON。字符串值统一加双引号并做最小转义。
     */
    static String maskSensitive(Map<String, Object> map) {
        if (map == null || map.isEmpty()) {
            return null;
        }
        StringBuilder sb = new StringBuilder("{");
        boolean first = true;
        for (Map.Entry<String, Object> e : map.entrySet()) {
            if (!first) {
                sb.append(',');
            }
            first = false;
            String key = e.getKey() == null ? "" : e.getKey().toLowerCase();
            Object value = e.getValue();
            String masked;
            if (value == null) {
                masked = "null";
            } else if (key.contains("phone") || key.contains("mobile") || key.contains("tel")) {
                masked = "\"" + maskPhone(String.valueOf(value)) + "\"";
            } else if (key.contains("hash") || key.contains("hmac") || key.contains("identitykey")) {
                masked = "\"[REDACTED]\"";
            } else if (key.contains("address") || key.contains("addr")) {
                masked = "\"" + maskAddress(String.valueOf(value)) + "\"";
            } else {
                masked = "\"" + escape(String.valueOf(value)) + "\"";
            }
            sb.append('"').append(escape(e.getKey() == null ? "" : e.getKey())).append("\":").append(masked);
        }
        return sb.append('}').toString();
    }

    /** 手机号掩码：11 位 → {@code 138****0001}；非法输入整值替换，避免漏脱。 */
    static String maskPhone(String raw) {
        if (raw == null) {
            return "[REDACTED]";
        }
        String s = raw.trim();
        if (s.matches("^1[3-9]\\d{9}$")) {
            return s.substring(0, 3) + "****" + s.substring(7);
        }
        // 拿不准的输入一律整值打码，宁可多脱，不可漏脱。
        return "[REDACTED]";
    }

    /** 地址脱敏：只留前 6 字，其余折叠为省略号；超短地址原样。 */
    static String maskAddress(String raw) {
        if (raw == null) {
            return "[REDACTED]";
        }
        String s = raw.trim();
        if (s.isEmpty()) {
            return "";
        }
        if (s.length() <= 6) {
            return s;
        }
        return s.substring(0, 6) + "…";
    }

    /** 最小 JSON 字符串转义：反斜杠、双引号、控制字符。 */
    private static String escape(String s) {
        if (s == null) {
            return "";
        }
        StringBuilder sb = new StringBuilder(s.length() + 8);
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '\\' -> sb.append("\\\\");
                case '"' -> sb.append("\\\"");
                case '\n' -> sb.append("\\n");
                case '\r' -> sb.append("\\r");
                case '\t' -> sb.append("\\t");
                default -> {
                    if (c < 0x20) {
                        sb.append(String.format("\\u%04x", (int) c));
                    } else {
                        sb.append(c);
                    }
                }
            }
        }
        return sb.toString();
    }
}
