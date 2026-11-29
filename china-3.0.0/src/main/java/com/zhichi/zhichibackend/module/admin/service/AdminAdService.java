package com.zhichi.zhichibackend.module.admin.service;

import com.zhichi.zhichibackend.common.api.PageResult;
import com.zhichi.zhichibackend.common.audit.AdminOperationLogger;
import com.zhichi.zhichibackend.common.exception.BizException;
import com.zhichi.zhichibackend.common.exception.ErrorCode;
import com.zhichi.zhichibackend.module.admin.dto.AdminAdQuery;
import com.zhichi.zhichibackend.module.admin.mapper.AdminAdMapper;
import com.zhichi.zhichibackend.module.admin.vo.AdminAdVO;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 平台后台 · 轮播图与广告投放（P3 阶段五）。
 *
 * <p><b>背景</b>：小程序 {@code admin-ads} 页面此前把轮播配置存在 {@code wx.storage}，
 * 后台改完只在本人手机上生效，换台设备就回退。本服务把这条链路改成真实库：
 * 计划落 {@code ad_campaign}，C 端 {@code AdController} 立刻能读到（同一张表，同一条 selectLive）。
 *
 * <p><b>状态机（显式白名单，不猜）</b>：
 * <pre>
 * draft   → online（要求 media_key 非空 + 广告位启用）
 * online  → paused | offline
 * paused  → online | offline
 * offline → online（重新上线同样要求 media_key + 广告位启用）
 * </pre>
 * 目标状态与当前状态相同、或不在白名单内 → 409。上线前校验"时段是否已过期"，
 * 过期计划仍允许置 online（可能先上线再改时间），但会在响应里带上状态由前端提示。
 *
 * <p><b>没有物理删除</b>：{@code ad_stats_daily} 对计划是 CASCADE，硬删会连历史投放数据一起删。
 * "删除"在后台等于"下线"（status=offline），页面文案与接口语义保持一致。
 */
@Service
public class AdminAdService {

    private static final Logger log = LoggerFactory.getLogger(AdminAdService.class);

    private static final String ACTION_CREATE = "ad.campaign.create";
    private static final String ACTION_UPDATE = "ad.campaign.update";
    private static final String ACTION_STATUS = "ad.campaign.status";
    private static final String TARGET_TYPE = "ad_campaign";

    private static final Set<String> STATUSES = Set.of("draft", "online", "paused", "offline");
    /** 与 C 端 {@code AdService.ctaOf} 支持的跳转类型保持一致；不支持的类型会让 C 端没有 CTA。 */
    private static final Set<String> LINK_TYPES = Set.of("none", "work", "shop", "page");
    private static final Set<String> CREATE_FIELDS = Set.of("position_code", "title", "subtitle",
            "media_key", "link_type", "link_id", "starts_at", "ends_at", "weight", "shop_id");
    private static final Set<String> UPDATE_FIELDS = Set.of("title", "subtitle", "media_key",
            "link_type", "link_id", "starts_at", "ends_at", "weight", "position_code");
    private static final Set<String> STATUS_FIELDS = Set.of("status", "note");

    private static final int MAX_TITLE = 128;
    private static final int MAX_MEDIA_KEY = 512;
    private static final DateTimeFormatter NO_STAMP = DateTimeFormatter.ofPattern("yyMMdd");

    private final AdminAdMapper mapper;
    private final AdminOperationLogger auditLogger;

    public AdminAdService(AdminAdMapper mapper, AdminOperationLogger auditLogger) {
        this.mapper = mapper;
        this.auditLogger = auditLogger;
    }

    public List<AdminAdMapper.PositionRow> positions() {
        return mapper.selectPositions();
    }

    public PageResult<AdminAdVO> list(AdminAdQuery query) {
        long total = mapper.countCampaigns(query.getPositionCode(), query.getStatus(),
                query.getKeyword(), query.getShopId());
        List<AdminAdMapper.CampaignRow> rows = mapper.selectCampaigns(query.getPositionCode(),
                query.getStatus(), query.getKeyword(), query.getShopId(),
                query.offset(), query.getPageSize());
        List<AdminAdVO> list = new ArrayList<>(rows.size());
        for (AdminAdMapper.CampaignRow row : rows) {
            list.add(toVO(row));
        }
        return PageResult.of(list, total, query.getPage(), query.getPageSize());
    }

    public AdminAdVO detail(String campaignNo) {
        return toVO(requireCampaign(campaignNo));
    }

    /**
     * 新建投放计划。
     *
     * <p>初始状态固定 {@code draft}：请求体不接受 {@code status}（出现即 400），
     * 避免"新建即上线"绕过上线前的素材/时段校验。
     */
    @Transactional
    public AdminAdVO create(Map<String, Object> body) {
        requireOnly(body, CREATE_FIELDS);

        String positionCode = requireString(body.get("position_code"), "position_code", 32);
        AdminAdMapper.PositionRow position = mapper.selectPositionByCode(positionCode);
        if (position == null) {
            throw BizException.invalidParam("广告位不存在：" + positionCode);
        }
        String title = requireString(body.get("title"), "title", MAX_TITLE);
        String subtitle = optionalString(body.get("subtitle"), MAX_TITLE, "subtitle");
        String mediaKey = optionalString(body.get("media_key"), MAX_MEDIA_KEY, "media_key");
        String linkType = requireLinkType(body.get("link_type"));
        String linkId = optionalString(body.get("link_id"), 64, "link_id");
        requireLinkConsistency(linkType, linkId);
        LocalDateTime startsAt = optionalTime(body.get("starts_at"), "starts_at");
        LocalDateTime endsAt = optionalTime(body.get("ends_at"), "ends_at");
        requireSchedule(startsAt, endsAt);
        Integer weight = optionalInt(body.get("weight"), "weight", 0, 10000);

        AdminAdMapper.CampaignRow row = new AdminAdMapper.CampaignRow();
        row.setCampaignNo(nextCampaignNo());
        row.setPositionId(position.getId());
        row.setShopId(body.get("shop_id") instanceof Number n ? n.longValue() : null);
        row.setTitle(title);
        // 这三列在库中是 NOT NULL DEFAULT ''，Java 侧不能传 null（否则 500 而不是用默认值）
        row.setSubtitle(subtitle == null ? "" : subtitle);
        row.setMediaKey(mediaKey == null ? "" : mediaKey);
        row.setLinkType(linkType);
        row.setLinkId(linkId == null ? "" : linkId);
        row.setScheduleType("period");
        row.setStartsAt(startsAt);
        row.setEndsAt(endsAt);
        row.setBudget(java.math.BigDecimal.ZERO);
        row.setDailyBudget(java.math.BigDecimal.ZERO);
        row.setBidAmount(java.math.BigDecimal.ZERO);
        row.setWeight(weight);
        row.setStatus("draft");

        mapper.insertCampaign(row);
        auditLogger.logRequired(ACTION_CREATE, TARGET_TYPE, row.getCampaignNo(), null,
                Map.of("positionCode", positionCode, "title", title, "status", "draft"));
        log.info("新建投放计划 no={} position={} title={}", row.getCampaignNo(), positionCode, title);
        return detail(row.getCampaignNo());
    }

    @Transactional
    public AdminAdVO update(String campaignNo, Map<String, Object> body) {
        requireOnly(body, UPDATE_FIELDS);
        AdminAdMapper.CampaignRow before = requireCampaign(campaignNo);

        String title = body.containsKey("title")
                ? requireString(body.get("title"), "title", MAX_TITLE) : null;
        String subtitle = body.containsKey("subtitle")
                ? optionalString(body.get("subtitle"), MAX_TITLE, "subtitle") : null;
        String mediaKey = body.containsKey("media_key")
                ? optionalString(body.get("media_key"), MAX_MEDIA_KEY, "media_key") : null;
        String linkType = body.containsKey("link_type") ? requireLinkType(body.get("link_type")) : null;
        String linkId = body.containsKey("link_id")
                ? optionalString(body.get("link_id"), 64, "link_id") : null;
        if (linkType != null || linkId != null) {
            requireLinkConsistency(linkType != null ? linkType : before.getLinkType(),
                    linkId != null ? linkId : before.getLinkId());
        }
        LocalDateTime startsAt = body.containsKey("starts_at")
                ? optionalTime(body.get("starts_at"), "starts_at") : null;
        LocalDateTime endsAt = body.containsKey("ends_at")
                ? optionalTime(body.get("ends_at"), "ends_at") : null;
        Integer weight = body.containsKey("weight")
                ? optionalInt(body.get("weight"), "weight", 0, 10000) : null;

        Long positionId = null;
        if (body.get("position_code") != null) {
            String code = requireString(body.get("position_code"), "position_code", 32);
            AdminAdMapper.PositionRow position = mapper.selectPositionByCode(code);
            if (position == null) {
                throw BizException.invalidParam("广告位不存在：" + code);
            }
            positionId = position.getId();
        }

        int updated = mapper.updateCampaign(campaignNo, title, subtitle, mediaKey, linkType,
                linkId, startsAt, endsAt, weight, positionId);
        if (updated == 0) {
            throw new BizException(ErrorCode.CONFLICT, "投放计划已变化，请刷新后重试");
        }

        auditLogger.logRequired(ACTION_UPDATE, TARGET_TYPE, campaignNo,
                Map.of("title", nullSafe(before.getTitle()), "status", before.getStatus()),
                Map.of("fields", String.join(",", body.keySet())));
        return detail(campaignNo);
    }

    /**
     * 状态流转（上线 / 暂停 / 下线）。
     *
     * <p>{@code to=online} 的两条硬校验：素材非空、广告位启用。缺素材的轮播在 C 端
     * 会渲染成空白块，这种"上线了但看不见"的问题必须在后台拦住。
     */
    @Transactional
    public AdminAdVO setStatus(String campaignNo, Map<String, Object> body) {
        requireOnly(body, STATUS_FIELDS);
        String to = requireString(body.get("status"), "status", 16);
        if (!STATUSES.contains(to)) {
            throw BizException.invalidParam("不支持的投放状态：" + to);
        }
        String note = optionalString(body.get("note"), 255, "note");

        AdminAdMapper.CampaignRow before = requireCampaign(campaignNo);
        String from = before.getStatus();
        if (from.equals(to)) {
            throw new BizException(ErrorCode.CONFLICT, "投放计划已是该状态，请刷新后重试");
        }
        requireTransition(from, to);
        if ("online".equals(to)) {
            requireOnlineReady(before);
        }

        int updated = mapper.updateStatus(campaignNo, from, to);
        if (updated == 0) {
            throw new BizException(ErrorCode.CONFLICT, "投放计划状态已变化，请刷新后重试");
        }
        auditLogger.logRequired(ACTION_STATUS, TARGET_TYPE, campaignNo,
                Map.of("status", from), Map.of("status", to, "note", nullSafe(note)));
        log.info("投放状态 no={} {}→{}", campaignNo, from, to);
        return detail(campaignNo);
    }

    /* ============================================================
     * 内部
     * ============================================================ */

    private static void requireTransition(String from, String to) {
        boolean legal = switch (from) {
            case "draft" -> "online".equals(to);
            case "online" -> "paused".equals(to) || "offline".equals(to);
            case "paused" -> "online".equals(to) || "offline".equals(to);
            case "offline" -> "online".equals(to);
            default -> false;
        };
        if (!legal) {
            throw new BizException(ErrorCode.CONFLICT,
                    "不允许的状态流转：" + from + " → " + to);
        }
    }

    private void requireOnlineReady(AdminAdMapper.CampaignRow row) {
        if (row.getMediaKey() == null || row.getMediaKey().isBlank()) {
            throw new BizException(ErrorCode.CONFLICT, "缺少素材（media_key），不能上线");
        }
        AdminAdMapper.PositionRow position = mapper.selectPositionByCode(row.getPositionCode());
        if (position == null || !Boolean.TRUE.equals(position.getEnabled())) {
            throw new BizException(ErrorCode.CONFLICT,
                    "广告位「" + row.getPositionCode() + "」已停用，不能上线");
        }
    }

    private AdminAdMapper.CampaignRow requireCampaign(String campaignNo) {
        if (campaignNo == null || campaignNo.isBlank()) {
            throw BizException.invalidParam("计划编号不能为空");
        }
        AdminAdMapper.CampaignRow row = mapper.selectCampaignByNo(campaignNo.trim());
        if (row == null) {
            throw BizException.notFound("投放计划");
        }
        return row;
    }

    /** {@code AD + yyMMdd + 4 位序号}；同日冲突由唯一键兜底（并发极低，不做重试循环）。 */
    private String nextCampaignNo() {
        String prefix = "AD" + LocalDateTime.now().format(NO_STAMP);
        String max = mapper.selectMaxCampaignNoByPrefix(prefix);
        int seq = 1;
        if (max != null && max.length() > prefix.length()) {
            try {
                seq = Integer.parseInt(max.substring(prefix.length())) + 1;
            } catch (NumberFormatException ignored) {
                seq = 1;
            }
        }
        return prefix + String.format("%04d", seq);
    }

    private static AdminAdVO toVO(AdminAdMapper.CampaignRow row) {
        AdminAdVO vo = new AdminAdVO();
        vo.setCampaignNo(row.getCampaignNo());
        vo.setShopId(row.getShopId());
        vo.setShopName(row.getShopName());
        vo.setPositionCode(row.getPositionCode());
        vo.setPositionName(row.getPositionName());
        vo.setTitle(row.getTitle());
        vo.setSubtitle(row.getSubtitle());
        vo.setMediaKey(row.getMediaKey());
        vo.setLinkType(row.getLinkType());
        vo.setLinkId(row.getLinkId());
        vo.setScheduleType(row.getScheduleType());
        vo.setStartsAt(row.getStartsAt());
        vo.setEndsAt(row.getEndsAt());
        vo.setBudget(row.getBudget());
        vo.setDailyBudget(row.getDailyBudget());
        vo.setBidAmount(row.getBidAmount());
        vo.setWeight(row.getWeight());
        vo.setStatus(row.getStatus());
        vo.setCreatedAt(row.getCreatedAt());
        vo.setUpdatedAt(row.getUpdatedAt());
        return vo;
    }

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

    private static String requireString(Object value, String field, int max) {
        if (!(value instanceof String raw) || raw.isBlank()) {
            throw BizException.invalidParam("缺少 " + field);
        }
        String text = raw.trim();
        if (text.length() > max) {
            throw BizException.invalidParam(field + " 不能超过 " + max + " 个字符");
        }
        return text;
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

    private static String requireLinkType(Object value) {
        String type = value instanceof String raw ? raw.trim() : "none";
        if (!LINK_TYPES.contains(type)) {
            throw BizException.invalidParam("link_type 只能是 none / work / shop / page");
        }
        return type;
    }

    private static void requireLinkConsistency(String linkType, String linkId) {
        boolean needsId = linkType != null && !"none".equals(linkType);
        if (needsId && (linkId == null || linkId.isBlank())) {
            throw BizException.invalidParam("link_type=" + linkType + " 时 link_id 必填");
        }
        if (!needsId && linkId != null && !linkId.isBlank()) {
            throw BizException.invalidParam("link_type=none 时不能传 link_id");
        }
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

    private static void requireSchedule(LocalDateTime startsAt, LocalDateTime endsAt) {
        if (startsAt != null && endsAt != null && !endsAt.isAfter(startsAt)) {
            throw BizException.invalidParam("ends_at 必须晚于 starts_at");
        }
    }

    private static Integer optionalInt(Object value, String field, int min, int max) {
        if (value == null) {
            return null;
        }
        if (!(value instanceof Number number)) {
            throw BizException.invalidParam(field + " 必须是整数");
        }
        int parsed = number.intValue();
        if (parsed < min || parsed > max) {
            throw BizException.invalidParam(field + " 必须在 " + min + " 与 " + max + " 之间");
        }
        return parsed;
    }

    private static String nullSafe(String value) {
        return value == null ? "" : value;
    }
}
