package com.zhichi.zhichibackend.module.content.service;

import com.zhichi.zhichibackend.common.audit.AdminOperationLogger;
import com.zhichi.zhichibackend.common.auth.Identity;
import com.zhichi.zhichibackend.common.exception.BizException;
import com.zhichi.zhichibackend.common.exception.ErrorCode;
import com.zhichi.zhichibackend.module.content.dto.AnnouncementSaveRequest;
import com.zhichi.zhichibackend.module.content.mapper.AnnouncementMapper;
import com.zhichi.zhichibackend.module.content.mapper.AnnouncementMapper.AnnouncementQuery;
import com.zhichi.zhichibackend.module.content.mapper.AnnouncementMapper.AnnouncementRow;
import com.zhichi.zhichibackend.module.content.mapper.AnnouncementMapper.ScopeCount;
import com.zhichi.zhichibackend.module.content.mapper.AnnouncementMapper.StatusCount;
import com.zhichi.zhichibackend.module.content.vo.AnnouncementPageVO;
import com.zhichi.zhichibackend.module.content.vo.AnnouncementVO;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 平台公告服务（P6 · C 线）。
 *
 * <p><b>字段与状态以库为准</b>（{@code platform_announcement} 注释）：
 * <ul>
 *   <li>type：notice / rule / activity / maintenance</li>
 *   <li>audience_scope：all / customer / artisan</li>
 *   <li>status：draft / scheduled / published / withdrawn</li>
 * </ul>
 *
 * <p><b>状态机</b>（与页面既有按钮契约一致，服务端只做收紧不放宽）：
 * <pre>
 *   新建   → 定时时间在未来 ? scheduled : published
 *   编辑   draft 保持 draft；scheduled / withdrawn 按定时时间重算 scheduled 或 published；
 *          published 不允许直接改（先下架，与页面"已发布不显示编辑"一致）
 *   publish: draft | scheduled → published
 *   withdraw: published | scheduled → withdrawn
 *   restore: withdrawn → draft
 *   delete: 仅 draft | withdrawn（页面 _canDelete 的既有规则）
 * </pre>
 *
 * <p><b>审计</b>：按总控计划 §5.6「运营写 → logBestEffort」，本模块所有写操作使用
 * {@code logBestEffort}，不新增 logRequired 条目（不扩大必写范围）。
 */
@Service
public class AnnouncementService {

    private static final Logger log = LoggerFactory.getLogger(AnnouncementService.class);

    static final String DRAFT = "draft";
    static final String SCHEDULED = "scheduled";
    static final String PUBLISHED = "published";
    static final String WITHDRAWN = "withdrawn";

    private static final Set<String> TYPES =
            new LinkedHashSet<>(List.of("notice", "rule", "activity", "maintenance"));
    private static final Set<String> SCOPES =
            new LinkedHashSet<>(List.of("all", "customer", "artisan"));
    private static final Set<String> STATUSES =
            new LinkedHashSet<>(List.of(DRAFT, SCHEDULED, PUBLISHED, WITHDRAWN));

    private static final int TITLE_MIN = 4;
    private static final int TITLE_MAX = 128;
    private static final int CONTENT_MIN = 10;
    private static final int CONTENT_MAX = 20000;

    private final AnnouncementMapper mapper;
    private final AdminOperationLogger auditLogger;
    private final Identity identity;

    public AnnouncementService(AnnouncementMapper mapper,
                               AdminOperationLogger auditLogger,
                               Identity identity) {
        this.mapper = mapper;
        this.auditLogger = auditLogger;
        this.identity = identity;
    }

    /* ============================================================
     * 查询
     * ============================================================ */

    /**
     * 条件分页 + KPI 聚合。
     *
     * <p>进入列表前先把到点的定时公告置为已发布（"公告定时生效"的出口条件）；
     * 这一步是幂等 UPDATE，不依赖定时任务进程。
     */
    @Transactional
    public AnnouncementPageVO list(String status, String type, String scope, String keyword,
                                   int page, int pageSize) {
        mapper.flushDueScheduled(LocalDateTime.now());

        AnnouncementQuery q = new AnnouncementQuery();
        q.setStatus(normalizeStatusFilter(status));
        q.setType(normalizeEnum(type, TYPES, "公告类型"));
        q.setAudienceScope(normalizeEnum(scope, SCOPES, "投放定向"));
        q.setKeyword(trimToNull(keyword));

        int safePage = Math.max(1, page);
        int safeSize = Math.min(100, Math.max(1, pageSize));
        long total = mapper.count(q);
        List<AnnouncementRow> rows = mapper.selectPage(q, (safePage - 1) * safeSize, safeSize);

        List<AnnouncementVO> list = new ArrayList<>(rows.size());
        for (AnnouncementRow row : rows) {
            list.add(toVO(row));
        }

        AnnouncementPageVO vo = new AnnouncementPageVO();
        vo.setList(list);
        vo.setTotal(total);
        vo.setPage(safePage);
        vo.setPageSize(safeSize);
        vo.setStats(buildStats(total));
        return vo;
    }

    public AnnouncementVO detail(long id) {
        return toVO(require(id));
    }

    /* ============================================================
     * 写操作
     * ============================================================ */

    /** 新建：定时时间在未来 → scheduled，否则直接 published（沿用页面既有行为）。 */
    @Transactional
    public AnnouncementVO create(AnnouncementSaveRequest req) {
        AnnouncementRow row = validateAndBuild(req, null);

        LocalDateTime now = LocalDateTime.now();
        LocalDateTime scheduledAt = ContentTimes.parse(req.getScheduledAt(), "定时发布时间", false);
        if (scheduledAt != null && scheduledAt.isAfter(now)) {
            row.setStatus(SCHEDULED);
            row.setScheduledAt(scheduledAt);
            row.setPublishedAt(null);
        } else {
            row.setStatus(PUBLISHED);
            row.setScheduledAt(null);
            row.setPublishedAt(now);
        }
        row.setCreatedBy(identity.id());

        mapper.insert(row);
        long id = row.getId();

        Map<String, Object> after = snapshot(id, row.getStatus(), row.getTitle());
        auditLogger.logBestEffort("announcement.create", "platform_announcement", String.valueOf(id), null, after);
        log.info("公告新建 id={} status={} by={}", id, row.getStatus(), row.getCreatedBy());

        return detail(id);
    }

    /**
     * 编辑：只改内容字段，状态按原状态重算。
     *
     * <p>已发布公告拒绝直接编辑（409）：页面对 published 不显示"编辑"，
     * 服务端保持一致，避免"发布后静默改内容且无下架痕迹"。
     */
    @Transactional
    public AnnouncementVO update(long id, AnnouncementSaveRequest req) {
        AnnouncementRow cur = require(id);
        if (PUBLISHED.equals(cur.getStatus())) {
            throw new BizException(ErrorCode.CONFLICT, "已发布公告需先下架再编辑");
        }

        AnnouncementRow row = validateAndBuild(req, cur);
        LocalDateTime now = LocalDateTime.now();
        LocalDateTime scheduledAt = ContentTimes.parse(req.getScheduledAt(), "定时发布时间", false);

        if (DRAFT.equals(cur.getStatus())) {
            // 草稿保持草稿（页面既有语义：草稿不会因为填了定时时间就自动发布）
            row.setStatus(DRAFT);
            row.setScheduledAt(scheduledAt);
            row.setPublishedAt(null);
        } else if (scheduledAt != null && scheduledAt.isAfter(now)) {
            row.setStatus(SCHEDULED);
            row.setScheduledAt(scheduledAt);
            row.setPublishedAt(cur.getPublishedAt());
        } else {
            row.setStatus(PUBLISHED);
            row.setScheduledAt(null);
            row.setPublishedAt(cur.getPublishedAt() == null ? now : cur.getPublishedAt());
        }
        row.setWithdrawnAt(cur.getWithdrawnAt());
        row.setExpectedStatus(cur.getStatus());

        int affected = mapper.updateContent(row);
        if (affected == 0) {
            throw new BizException(ErrorCode.CONFLICT, "公告状态已变化，请刷新后重试");
        }

        Map<String, Object> before = snapshot(id, cur.getStatus(), cur.getTitle());
        Map<String, Object> after = snapshot(id, row.getStatus(), row.getTitle());
        auditLogger.logBestEffort("announcement.update", "platform_announcement", String.valueOf(id), before, after);

        return detail(id);
    }

    /** 发布：draft / scheduled → published。 */
    @Transactional
    public AnnouncementVO publish(long id) {
        AnnouncementRow cur = require(id);
        if (PUBLISHED.equals(cur.getStatus())) {
            throw new BizException(ErrorCode.CONFLICT, "公告已发布");
        }
        int affected = mapper.markPublished(id, LocalDateTime.now());
        if (affected == 0) {
            throw new BizException(ErrorCode.CONFLICT, "当前状态不可发布（仅草稿或待发布可发布）");
        }
        Map<String, Object> before = snapshot(id, cur.getStatus(), cur.getTitle());
        Map<String, Object> after = snapshot(id, PUBLISHED, cur.getTitle());
        auditLogger.logBestEffort("announcement.publish", "platform_announcement", String.valueOf(id), before, after);
        return detail(id);
    }

    /** 下架：published / scheduled → withdrawn。 */
    @Transactional
    public AnnouncementVO withdraw(long id) {
        AnnouncementRow cur = require(id);
        if (WITHDRAWN.equals(cur.getStatus())) {
            throw new BizException(ErrorCode.CONFLICT, "公告已下架");
        }
        int affected = mapper.markWithdrawn(id, LocalDateTime.now());
        if (affected == 0) {
            throw new BizException(ErrorCode.CONFLICT, "当前状态不可下架（仅已发布或待发布可下架）");
        }
        Map<String, Object> before = snapshot(id, cur.getStatus(), cur.getTitle());
        Map<String, Object> after = snapshot(id, WITHDRAWN, cur.getTitle());
        auditLogger.logBestEffort("announcement.withdraw", "platform_announcement", String.valueOf(id), before, after);
        return detail(id);
    }

    /** 转为草稿：withdrawn → draft（清空定时时间）。 */
    @Transactional
    public AnnouncementVO restore(long id) {
        AnnouncementRow cur = require(id);
        if (!WITHDRAWN.equals(cur.getStatus())) {
            throw new BizException(ErrorCode.CONFLICT, "仅已下架公告可转为草稿");
        }
        int affected = mapper.markDraft(id);
        if (affected == 0) {
            throw new BizException(ErrorCode.CONFLICT, "公告状态已变化，请刷新后重试");
        }
        Map<String, Object> before = snapshot(id, cur.getStatus(), cur.getTitle());
        Map<String, Object> after = snapshot(id, DRAFT, cur.getTitle());
        auditLogger.logBestEffort("announcement.restore", "platform_announcement", String.valueOf(id), before, after);
        return detail(id);
    }

    /** 删除：仅 draft / withdrawn（物理删除，已读记录随外键级联）。 */
    @Transactional
    public void delete(long id) {
        AnnouncementRow cur = require(id);
        int affected = mapper.deleteById(id);
        if (affected == 0) {
            throw new BizException(ErrorCode.CONFLICT, "仅草稿或已下架公告可删除，请先下架");
        }
        Map<String, Object> before = snapshot(id, cur.getStatus(), cur.getTitle());
        auditLogger.logBestEffort("announcement.delete", "platform_announcement",
                String.valueOf(id), before, null);
        log.info("公告删除 id={} status={}", id, cur.getStatus());
    }

    /* ============================================================
     * 内部
     * ============================================================ */

    private AnnouncementRow require(long id) {
        AnnouncementRow row = mapper.selectById(id);
        if (row == null) {
            throw BizException.notFound("公告");
        }
        return row;
    }

    /** 入参校验 + 组装可写字段（状态与时间戳由调用方决定）。 */
    private AnnouncementRow validateAndBuild(AnnouncementSaveRequest req, AnnouncementRow cur) {
        if (req == null) {
            throw BizException.invalidParam("请求体不能为空");
        }
        String title = trimToNull(req.getTitle());
        if (title == null) {
            throw BizException.invalidParam("请填写公告标题");
        }
        if (title.length() < TITLE_MIN) {
            throw BizException.invalidParam("标题不少于 " + TITLE_MIN + " 个字");
        }
        if (title.length() > TITLE_MAX) {
            throw BizException.invalidParam("标题不能超过 " + TITLE_MAX + " 个字");
        }
        String content = req.getContent() == null ? "" : req.getContent().trim();
        if (content.isEmpty()) {
            throw BizException.invalidParam("请填写公告正文");
        }
        if (content.length() < CONTENT_MIN) {
            throw BizException.invalidParam("正文不少于 " + CONTENT_MIN + " 个字，请补充说明");
        }
        if (content.length() > CONTENT_MAX) {
            throw BizException.invalidParam("正文过长（上限 " + CONTENT_MAX + " 字）");
        }

        String type = normalizeEnum(req.getType(), TYPES, "公告类型");
        if (type == null) {
            type = cur == null ? "notice" : cur.getType();
        }
        String scope = normalizeEnum(req.getAudienceScope(), SCOPES, "投放定向");
        if (scope == null) {
            scope = cur == null ? "all" : cur.getAudienceScope();
        }

        AnnouncementRow row = new AnnouncementRow();
        row.setId(cur == null ? null : cur.getId());
        row.setTitle(title);
        row.setContent(content);
        row.setType(type);
        row.setAudienceScope(scope);
        row.setIsTop(Boolean.TRUE.equals(req.getIsTop()));
        return row;
    }

    private String normalizeStatusFilter(String status) {
        if (status == null || status.isBlank()) {
            return null;
        }
        String s = status.trim().toLowerCase();
        if ("all".equals(s)) {
            return null;
        }
        if (!STATUSES.contains(s)) {
            throw BizException.invalidParam("公告状态只能是 draft / scheduled / published / withdrawn");
        }
        return s;
    }

    /** 枚举收敛为库取值；空值返回 null（由调用方决定默认值）。 */
    private static String normalizeEnum(String raw, Set<String> allowed, String field) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String s = raw.trim().toLowerCase();
        if (!allowed.contains(s)) {
            throw BizException.invalidParam(field + "取值不合法：" + raw);
        }
        return s;
    }

    private static String trimToNull(String raw) {
        if (raw == null) {
            return null;
        }
        String s = raw.trim();
        return s.isEmpty() ? null : s;
    }

    private Map<String, Object> buildStats(long total) {
        Map<String, Object> stats = new LinkedHashMap<>();
        stats.put("published", 0);
        stats.put("scheduled", 0);
        stats.put("draft", 0);
        stats.put("withdrawn", 0);
        for (StatusCount sc : mapper.countByStatus()) {
            if (sc == null || sc.getStatus() == null) {
                continue;
            }
            stats.put(sc.getStatus(), sc.getCnt() == null ? 0 : sc.getCnt());
        }
        stats.put("total", total);
        stats.put("views", mapper.countReads());
        // 定向分布：键用库取值（all / customer / artisan），前端负责文案映射
        stats.put("scope_all", 0);
        stats.put("scope_customer", 0);
        stats.put("scope_artisan", 0);
        List<ScopeCount> scopes = mapper.countByScope();
        for (ScopeCount sc : scopes) {
            if (sc != null && sc.getAudienceScope() != null) {
                stats.put("scope_" + sc.getAudienceScope(), sc.getCnt() == null ? 0 : sc.getCnt());
            }
        }
        return stats;
    }

    private static Map<String, Object> snapshot(long id, String status, String title) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", id);
        m.put("title", title);
        m.put("status", status);
        return m;
    }

    private static AnnouncementVO toVO(AnnouncementRow row) {
        AnnouncementVO vo = new AnnouncementVO();
        vo.setId(row.getId());
        vo.setTitle(row.getTitle());
        vo.setContent(row.getContent());
        vo.setType(row.getType());
        vo.setAudienceScope(row.getAudienceScope());
        vo.setIsTop(Boolean.TRUE.equals(row.getIsTop()));
        vo.setStatus(row.getStatus());
        vo.setScheduledAt(row.getScheduledAt());
        vo.setPublishedAt(row.getPublishedAt());
        vo.setWithdrawnAt(row.getWithdrawnAt());
        vo.setCreatedAt(row.getCreatedAt());
        vo.setReadCount(row.getReadCount() == null ? 0 : row.getReadCount());
        return vo;
    }
}
