package com.zhichi.zhichibackend.module.admin.service;

import com.zhichi.zhichibackend.common.api.PageResult;
import com.zhichi.zhichibackend.common.audit.AdminOperationLogger;
import com.zhichi.zhichibackend.common.exception.BizException;
import com.zhichi.zhichibackend.common.exception.ErrorCode;
import com.zhichi.zhichibackend.module.admin.dto.AdminBidQuery;
import com.zhichi.zhichibackend.module.admin.mapper.AdminBidMapper;
import com.zhichi.zhichibackend.module.shop.mapper.ShopMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 平台后台 · 关键词竞价管理。
 *
 * <p><b>为什么后台能改商家的出价</b>：关键词竞价在小程序里就是"平台管理员代商家配置"的能力
 * （{@code admin-bid} 页面），迁移到 PC 端后语义不变。所有写操作都进审计，
 * 且不接受 {@code quality_score}——质量分是系统评估结果，人工可改就等于可以刷排名。
 *
 * <p><b>删除 = 停用</b>：见 {@link AdminBidMapper} 类注释（CASCADE 会带走历史统计）。
 */
@Service
public class AdminBidService {

    private static final Logger log = LoggerFactory.getLogger(AdminBidService.class);

    private static final String ACTION_CREATE = "ad.bid.create";
    private static final String ACTION_UPDATE = "ad.bid.update";
    private static final String ACTION_STATUS = "ad.bid.status";
    private static final String TARGET_TYPE = "keyword_bid";

    private static final Set<String> MATCH_TYPES = Set.of("exact", "phrase", "broad");
    private static final Set<String> LANDING_TYPES = Set.of("product", "shop", "page");
    private static final Set<String> STATUSES = Set.of("enabled", "disabled");
    private static final Set<String> CREATE_FIELDS = Set.of("shop_id", "keyword", "match_type",
            "bid_amount", "daily_budget", "region_code", "landing_type", "landing_id",
            "starts_at", "ends_at");
    private static final Set<String> UPDATE_FIELDS = Set.of("keyword", "match_type", "bid_amount",
            "daily_budget", "region_code", "landing_type", "landing_id", "starts_at", "ends_at");
    private static final Set<String> STATUS_FIELDS = Set.of("status", "note");

    private static final BigDecimal MAX_BID = new BigDecimal("100000.00");
    private static final int MAX_KEYWORD = 64;

    private final AdminBidMapper mapper;
    private final ShopMapper shopMapper;
    private final AdminOperationLogger auditLogger;

    public AdminBidService(AdminBidMapper mapper, ShopMapper shopMapper,
                           AdminOperationLogger auditLogger) {
        this.mapper = mapper;
        this.shopMapper = shopMapper;
        this.auditLogger = auditLogger;
    }

    public PageResult<AdminBidMapper.Row> list(AdminBidQuery query) {
        long total = mapper.countBids(query.getStatus(), query.getKeyword(), query.getShopId());
        List<AdminBidMapper.Row> rows = mapper.selectBids(query.getStatus(), query.getKeyword(),
                query.getShopId(), query.offset(), query.getPageSize());
        return PageResult.of(rows, total, query.getPage(), query.getPageSize());
    }

    public AdminBidMapper.Row detail(long id) {
        AdminBidMapper.Row row = mapper.selectById(id);
        if (row == null) {
            throw BizException.notFound("关键词");
        }
        return row;
    }

    @Transactional
    public AdminBidMapper.Row create(Map<String, Object> body) {
        requireOnly(body, CREATE_FIELDS);

        long shopId = requireId(body.get("shop_id"), "shop_id");
        if (shopMapper.selectById(shopId) == null) {
            throw BizException.notFound("店铺");
        }
        String keyword = requireKeyword(body.get("keyword"));
        String matchType = requireEnum(body.get("match_type"), MATCH_TYPES, "match_type", "exact");
        BigDecimal bidAmount = requireAmount(body.get("bid_amount"), "bid_amount");
        BigDecimal dailyBudget = optionalAmount(body.get("daily_budget"), "daily_budget");
        String regionCode = optionalString(body.get("region_code"), 32, "region_code");
        String landingType = requireEnum(body.get("landing_type"), LANDING_TYPES, "landing_type", "product");
        Long landingId = optionalId(body.get("landing_id"), "landing_id");
        if (!"page".equals(landingType) && landingId == null) {
            throw BizException.invalidParam("landing_type=" + landingType + " 时 landing_id 必填");
        }
        LocalDateTime startsAt = optionalTime(body.get("starts_at"), "starts_at");
        LocalDateTime endsAt = optionalTime(body.get("ends_at"), "ends_at");
        if (startsAt != null && endsAt != null && !endsAt.isAfter(startsAt)) {
            throw BizException.invalidParam("ends_at 必须晚于 starts_at");
        }

        AdminBidMapper.Row row = new AdminBidMapper.Row();
        row.setShopId(shopId);
        row.setKeyword(keyword);
        row.setMatchType(matchType);
        row.setBidAmount(bidAmount);
        row.setDailyBudget(dailyBudget == null ? BigDecimal.ZERO : dailyBudget);
        row.setRegionCode(regionCode == null ? "" : regionCode);
        row.setLandingType(landingType);
        row.setLandingId(landingId);
        row.setStatus("enabled");
        row.setStartsAt(startsAt);
        row.setEndsAt(endsAt);

        mapper.insertBid(row);
        long id = row.getId();
        auditLogger.logRequired(ACTION_CREATE, TARGET_TYPE, String.valueOf(id), null,
                Map.of("shopId", String.valueOf(shopId), "keyword", keyword,
                        "bidAmount", bidAmount.toPlainString()));
        log.info("新增关键词竞价 id={} shop={} keyword={} bid={}", id, shopId, keyword, bidAmount);
        return detail(id);
    }

    @Transactional
    public AdminBidMapper.Row update(long id, Map<String, Object> body) {
        requireOnly(body, UPDATE_FIELDS);
        AdminBidMapper.Row before = detail(id);

        String keyword = body.containsKey("keyword")
                ? requireKeyword(body.get("keyword")) : null;
        String matchType = body.containsKey("match_type")
                ? requireEnum(body.get("match_type"), MATCH_TYPES, "match_type", null) : null;
        BigDecimal bidAmount = body.containsKey("bid_amount")
                ? requireAmount(body.get("bid_amount"), "bid_amount") : null;
        BigDecimal dailyBudget = body.containsKey("daily_budget")
                ? optionalAmount(body.get("daily_budget"), "daily_budget") : null;
        String regionCode = body.containsKey("region_code")
                ? optionalString(body.get("region_code"), 32, "region_code") : null;
        String landingType = body.containsKey("landing_type")
                ? requireEnum(body.get("landing_type"), LANDING_TYPES, "landing_type", null) : null;
        Long landingId = body.containsKey("landing_id")
                ? optionalId(body.get("landing_id"), "landing_id") : null;
        LocalDateTime startsAt = body.containsKey("starts_at")
                ? optionalTime(body.get("starts_at"), "starts_at") : null;
        LocalDateTime endsAt = body.containsKey("ends_at")
                ? optionalTime(body.get("ends_at"), "ends_at") : null;

        int updated = mapper.updateBid(id, keyword, matchType, bidAmount, dailyBudget,
                regionCode, landingType, landingId, startsAt, endsAt);
        if (updated == 0) {
            throw new BizException(ErrorCode.CONFLICT, "关键词已变化，请刷新后重试");
        }
        auditLogger.logRequired(ACTION_UPDATE, TARGET_TYPE, String.valueOf(id),
                Map.of("keyword", nullSafe(before.getKeyword()),
                        "bidAmount", before.getBidAmount() == null
                                ? "0" : before.getBidAmount().toPlainString()),
                Map.of("fields", String.join(",", body.keySet())));
        return detail(id);
    }

    /**
     * 启用 / 停用（"删除"在后台落为停用）。
     *
     * <p>幂等不做特殊处理：目标状态与当前一致时返回 409，提示页面刷新——
     * 静默 200 会让运营以为"刚刚才改成功"，掩盖了并发改动。
     */
    @Transactional
    public AdminBidMapper.Row setStatus(long id, Map<String, Object> body) {
        requireOnly(body, STATUS_FIELDS);
        String to = body.get("status") instanceof String raw ? raw.trim() : "";
        if (!STATUSES.contains(to)) {
            throw BizException.invalidParam("status 只能是 enabled / disabled");
        }
        String note = optionalString(body.get("note"), 255, "note");

        AdminBidMapper.Row before = detail(id);
        if (to.equals(before.getStatus())) {
            throw new BizException(ErrorCode.CONFLICT, "关键词已是该状态，请刷新后重试");
        }
        int updated = mapper.updateStatus(id, before.getStatus(), to);
        if (updated == 0) {
            throw new BizException(ErrorCode.CONFLICT, "关键词状态已变化，请刷新后重试");
        }
        auditLogger.logRequired(ACTION_STATUS, TARGET_TYPE, String.valueOf(id),
                Map.of("status", before.getStatus()),
                Map.of("status", to, "note", nullSafe(note)));
        log.info("关键词状态 id={} {}→{}", id, before.getStatus(), to);
        return detail(id);
    }

    /* ============================================================
     * 校验
     * ============================================================ */

    private static void requireOnly(Map<String, Object> body, Set<String> allowed) {
        if (body == null || body.isEmpty()) {
            throw BizException.invalidParam("请求体不能为空");
        }
        for (String key : body.keySet()) {
            if (!allowed.contains(key)) {
                throw BizException.invalidParam("不支持的字段：" + key);
            }
        }
    }

    private static long requireId(Object value, String field) {
        if (!(value instanceof Number number)) {
            throw BizException.invalidParam(field + " 必须是数字");
        }
        return number.longValue();
    }

    private static Long optionalId(Object value, String field) {
        if (value == null) {
            return null;
        }
        return requireId(value, field);
    }

    private static String requireKeyword(Object value) {
        if (!(value instanceof String raw) || raw.isBlank()) {
            throw BizException.invalidParam("keyword 不能为空");
        }
        String keyword = raw.trim();
        if (keyword.length() > MAX_KEYWORD) {
            throw BizException.invalidParam("keyword 不能超过 " + MAX_KEYWORD + " 个字符");
        }
        return keyword;
    }

    private static String requireEnum(Object value, Set<String> allowed, String field, String fallback) {
        if (value == null) {
            if (fallback != null) {
                return fallback;
            }
            throw BizException.invalidParam(field + " 不能为空");
        }
        if (!(value instanceof String raw) || !allowed.contains(raw.trim())) {
            throw BizException.invalidParam("不支持的 " + field + "：" + value);
        }
        return raw.trim();
    }

    private static BigDecimal requireAmount(Object value, String field) {
        BigDecimal amount = toAmount(value, field);
        if (amount == null) {
            throw BizException.invalidParam(field + " 不能为空");
        }
        if (amount.compareTo(BigDecimal.ZERO) < 0 || amount.compareTo(MAX_BID) > 0) {
            throw BizException.invalidParam(field + " 必须在 0 与 " + MAX_BID.toPlainString() + " 之间");
        }
        return amount;
    }

    private static BigDecimal optionalAmount(Object value, String field) {
        BigDecimal amount = toAmount(value, field);
        if (amount != null && (amount.compareTo(BigDecimal.ZERO) < 0
                || amount.compareTo(MAX_BID) > 0)) {
            throw BizException.invalidParam(field + " 必须在 0 与 " + MAX_BID.toPlainString() + " 之间");
        }
        return amount;
    }

    private static BigDecimal toAmount(Object value, String field) {
        if (value == null) {
            return null;
        }
        if (!(value instanceof Number number)) {
            throw BizException.invalidParam(field + " 必须是数字");
        }
        return BigDecimal.valueOf(number.doubleValue()).setScale(2, RoundingMode.HALF_UP);
    }

    private static String optionalString(Object value, int max, String field) {
        if (value == null) {
            return null;
        }
        if (!(value instanceof String raw)) {
            throw BizException.invalidParam(field + " 必须是字符串");
        }
        String text = raw.trim();
        if (text.length() > max) {
            throw BizException.invalidParam(field + " 不能超过 " + max + " 个字符");
        }
        return text;
    }

    private static LocalDateTime optionalTime(Object value, String field) {
        if (value == null) {
            return null;
        }
        if (!(value instanceof String raw) || raw.isBlank()) {
            throw BizException.invalidParam(field + " 必须是 yyyy-MM-dd HH:mm:ss");
        }
        try {
            return LocalDateTime.parse(raw.trim().replace('T', ' '),
                    DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"));
        } catch (DateTimeParseException e) {
            throw BizException.invalidParam(field + " 必须是 yyyy-MM-dd HH:mm:ss");
        }
    }

    private static String nullSafe(String value) {
        return value == null ? "" : value;
    }
}
