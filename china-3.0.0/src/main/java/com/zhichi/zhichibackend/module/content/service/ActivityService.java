package com.zhichi.zhichibackend.module.content.service;

import com.zhichi.zhichibackend.common.audit.AdminOperationLogger;
import com.zhichi.zhichibackend.common.auth.Identity;
import com.zhichi.zhichibackend.common.exception.BizException;
import com.zhichi.zhichibackend.common.exception.ErrorCode;
import com.zhichi.zhichibackend.module.content.dto.ActivityApplicationCreateRequest;
import com.zhichi.zhichibackend.module.content.dto.ActivityResultRequest;
import com.zhichi.zhichibackend.module.content.dto.ActivitySaveRequest;
import com.zhichi.zhichibackend.module.content.dto.ApplicationReviewRequest;
import com.zhichi.zhichibackend.module.content.mapper.ActivityMapper;
import com.zhichi.zhichibackend.module.content.mapper.ActivityMapper.ActivityQuery;
import com.zhichi.zhichibackend.module.content.mapper.ActivityMapper.ActivityRow;
import com.zhichi.zhichibackend.module.content.mapper.ActivityMapper.ApplicationRow;
import com.zhichi.zhichibackend.module.content.mapper.ActivityMapper.ResultRow;
import com.zhichi.zhichibackend.module.content.mapper.ActivityMapper.StatusCount;
import com.zhichi.zhichibackend.module.content.vo.ActivityApplicationVO;
import com.zhichi.zhichibackend.module.content.vo.ActivityPageVO;
import com.zhichi.zhichibackend.module.content.vo.ActivityResultVO;
import com.zhichi.zhichibackend.module.content.vo.ActivityVO;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 运营活动服务（P6 · C 线）。
 *
 * <p><b>状态以库为准</b>（{@code operation_activity.status} 注释）：
 * {@code draft / enrolling / online / ended}。页面历史上用 {@code enroll / review} 两个词，
 * 这里不写库、不做同义兼容——{@code review} 阶段在库中没有对应值，已随本次接入取消。
 *
 * <p><b>状态机</b>（唯一合法边，其余一律 409）：
 * <pre>
 *   draft     → enrolling   （开放报名）
 *   enrolling → online      （上线；需至少 1 家报名审核通过 —— 页面既有规则）
 *   online    → ended       （结束；也可由"回收效果"一步完成）
 * </pre>
 *
 * <p><b>报名</b>：仅 {@code enrolling} 可报名；席位上限取 {@code slots}，
 * 重复报名由 {@code uk_activity_shop} 兜底；审核只对 {@code pending} 生效。
 *
 * <p><b>审计</b>：运营写 → {@code logBestEffort}（总控计划 §5.6），不新增必写条目。
 */
@Service
public class ActivityService {

    private static final Logger log = LoggerFactory.getLogger(ActivityService.class);

    static final String DRAFT = "draft";
    static final String ENROLLING = "enrolling";
    static final String ONLINE = "online";
    static final String ENDED = "ended";

    private static final String APP_PENDING = "pending";
    private static final String APP_APPROVED = "approved";
    private static final String APP_REJECTED = "rejected";

    private static final Set<String> TYPES =
            new LinkedHashSet<>(List.of("discount", "new_arrival", "festival", "live"));
    private static final Set<String> STATUSES =
            new LinkedHashSet<>(List.of(DRAFT, ENROLLING, ONLINE, ENDED));

    private static final int TITLE_MAX = 128;
    private static final int DESC_MAX = 2000;
    private static final int BANNER_MAX = 512;
    private static final int NOTE_MAX = 512;

    private final ActivityMapper mapper;
    private final ActivityNoGenerator noGenerator;
    private final AdminOperationLogger auditLogger;
    private final Identity identity;

    public ActivityService(ActivityMapper mapper,
                           ActivityNoGenerator noGenerator,
                           AdminOperationLogger auditLogger,
                           Identity identity) {
        this.mapper = mapper;
        this.noGenerator = noGenerator;
        this.auditLogger = auditLogger;
        this.identity = identity;
    }

    /* ============================================================
     * 查询
     * ============================================================ */

    @Transactional(readOnly = true)
    public ActivityPageVO list(String status, String keyword, int page, int pageSize) {
        ActivityQuery q = new ActivityQuery();
        q.setStatus(normalizeEnum(status, STATUSES, "活动状态", true));
        q.setKeyword(keyword == null || keyword.isBlank() ? null : keyword.trim());

        int safePage = Math.max(1, page);
        int safeSize = Math.min(100, Math.max(1, pageSize));
        long total = mapper.count(q);
        List<ActivityRow> rows = mapper.selectPage(q, (safePage - 1) * safeSize, safeSize);

        List<ActivityVO> list = new ArrayList<>(rows.size());
        for (ActivityRow row : rows) {
            list.add(toVO(row, false));
        }

        ActivityPageVO vo = new ActivityPageVO();
        vo.setList(list);
        vo.setTotal(total);
        vo.setPage(safePage);
        vo.setPageSize(safeSize);
        vo.setStats(buildStats(total));
        return vo;
    }

    @Transactional(readOnly = true)
    public ActivityVO detail(long id) {
        return toVO(require(id), true);
    }

    /* ============================================================
     * 活动写操作
     * ============================================================ */

    @Transactional
    public ActivityVO create(ActivitySaveRequest req) {
        ActivityRow row = validateAndBuild(req, null);
        row.setActivityNo(noGenerator.next());
        row.setCreatedBy(identity.id());
        mapper.insert(row);

        long id = row.getId();
        Map<String, Object> after = snapshot(id, row.getActivityNo(), DRAFT);
        auditLogger.logBestEffort("activity.create", "operation_activity", row.getActivityNo(), null, after);
        log.info("活动新建 id={} no={} by={}", id, row.getActivityNo(), row.getCreatedBy());
        return detail(id);
    }

    /**
     * 编辑活动内容。
     *
     * <p>不触碰 {@code status}：状态只走 {@link #changeStatus}，
     * 避免"改个日期顺手把已结束活动改回进行中"。
     */
    @Transactional
    public ActivityVO update(long id, ActivitySaveRequest req) {
        ActivityRow cur = require(id);
        ActivityRow row = validateAndBuild(req, cur);
        row.setId(id);
        row.setActivityNo(cur.getActivityNo());

        int affected = mapper.update(row);
        if (affected == 0) {
            throw BizException.notFound("活动");
        }

        Map<String, Object> before = snapshot(id, cur.getActivityNo(), cur.getStatus());
        Map<String, Object> after = snapshot(id, cur.getActivityNo(), cur.getStatus());
        after.put("title", row.getTitle());
        auditLogger.logBestEffort("activity.update", "operation_activity", cur.getActivityNo(), before, after);
        return detail(id);
    }

    /** 状态流转：只允许 draft→enrolling→online→ended。 */
    @Transactional
    public ActivityVO changeStatus(long id, String target) {
        ActivityRow cur = require(id);
        String to = normalizeEnum(target, STATUSES, "活动状态", false);
        if (to == null) {
            throw BizException.invalidParam("目标状态不能为空");
        }
        if (!isLegalEdge(cur.getStatus(), to)) {
            throw new BizException(ErrorCode.CONFLICT,
                    "不允许从「" + statusText(cur.getStatus()) + "」直接变更为「" + statusText(to) + "」");
        }
        if (ONLINE.equals(to)) {
            int approved = mapper.countApprovedApplications(id);
            if (approved <= 0) {
                // 页面既有规则：至少 1 家商家审核通过后才能上线
                throw new BizException(ErrorCode.CONFLICT, "至少需 1 家商家审核通过后才能上线");
            }
        }
        int affected = mapper.updateStatus(id, cur.getStatus(), to);
        if (affected == 0) {
            throw new BizException(ErrorCode.CONFLICT, "活动状态已变化，请刷新后重试");
        }
        Map<String, Object> before = snapshot(id, cur.getActivityNo(), cur.getStatus());
        Map<String, Object> after = snapshot(id, cur.getActivityNo(), to);
        auditLogger.logBestEffort("activity.status", "operation_activity", cur.getActivityNo(), before, after);
        return detail(id);
    }

    /** 删除：仅 draft / ended（报名记录随外键级联，属既有库规则）。 */
    @Transactional
    public void delete(long id) {
        ActivityRow cur = require(id);
        int affected = mapper.deleteById(id);
        if (affected == 0) {
            throw new BizException(ErrorCode.CONFLICT, "仅筹备中或已结束的活动可删除");
        }
        Map<String, Object> before = snapshot(id, cur.getActivityNo(), cur.getStatus());
        auditLogger.logBestEffort("activity.delete", "operation_activity", cur.getActivityNo(), before, null);
        log.info("活动删除 id={} no={}", id, cur.getActivityNo());
    }

    /* ============================================================
     * 报名
     * ============================================================ */

    /** 平台代报名：仅报名期（enrolling）可报名，席位与重复报名在此判定。 */
    @Transactional
    public ActivityApplicationVO createApplication(long activityId, ActivityApplicationCreateRequest req) {
        ActivityRow act = require(activityId);
        if (!ENROLLING.equals(act.getStatus())) {
            throw new BizException(ErrorCode.CONFLICT, "当前不在报名期（仅报名中可添加报名）");
        }
        if (req == null || req.getShopId() == null) {
            throw BizException.invalidParam("请选择报名店铺");
        }
        int used = mapper.countApplications(activityId);
        int slots = act.getSlots() == null ? 0 : act.getSlots();
        if (slots > 0 && used >= slots) {
            throw new BizException(ErrorCode.CONFLICT, "报名席位已满");
        }
        BigDecimal discount = req.getDiscount() == null ? BigDecimal.ZERO : req.getDiscount();
        validateDiscount(discount);

        ApplicationRow row = new ApplicationRow();
        row.setActivityId(activityId);
        row.setShopId(req.getShopId());
        row.setWorksCount(req.getWorksCount() == null ? 0 : Math.max(0, req.getWorksCount()));
        row.setDiscount(discount);
        try {
            mapper.insertApplication(row);
        } catch (DuplicateKeyException e) {
            // uk_activity_shop：同一活动同一店铺只能报名一次
            throw new BizException(ErrorCode.CONFLICT, "该商家已报名本活动");
        }

        Map<String, Object> after = new LinkedHashMap<>();
        after.put("activityId", activityId);
        after.put("applicationId", row.getId());
        after.put("shopId", row.getShopId());
        after.put("status", APP_PENDING);
        auditLogger.logBestEffort("activity.application.create", "activity_application",
                String.valueOf(row.getId()), null, after);

        return toApplicationVO(mapper.selectApplication(activityId, row.getId()));
    }

    /** 单条审核：仅 pending 可审，decision 只能是 approved / rejected。 */
    @Transactional
    public ActivityApplicationVO reviewApplication(long activityId, long applicationId,
                                                   ApplicationReviewRequest req) {
        ActivityRow act = require(activityId);
        ApplicationRow app = mapper.selectApplication(activityId, applicationId);
        if (app == null) {
            throw BizException.notFound("报名记录");
        }
        String decision = normalizeDecision(req == null ? null : req.getDecision());
        String note = req == null || req.getNote() == null ? "" : req.getNote().trim();
        if (note.length() > NOTE_MAX) {
            throw BizException.invalidParam("审核意见不能超过 " + NOTE_MAX + " 个字");
        }
        if (APP_REJECTED.equals(decision) && note.isEmpty()) {
            // 与入驻审批一致：驳回必须给理由，便于商家申诉
            throw BizException.invalidParam("驳回必须填写审核意见");
        }
        if (!APP_PENDING.equals(app.getStatus())) {
            throw new BizException(ErrorCode.CONFLICT, "该报名已审核，不能重复处理");
        }

        int affected = mapper.reviewApplication(activityId, applicationId, decision, note, LocalDateTime.now());
        if (affected == 0) {
            throw new BizException(ErrorCode.CONFLICT, "该报名已被并发处理");
        }

        Map<String, Object> before = new LinkedHashMap<>();
        before.put("activityId", activityId);
        before.put("applicationId", applicationId);
        before.put("status", app.getStatus());
        Map<String, Object> after = new LinkedHashMap<>(before);
        after.put("status", decision);
        after.put("activityNo", act.getActivityNo());
        auditLogger.logBestEffort("activity.application.review", "activity_application",
                String.valueOf(applicationId), before, after);

        return toApplicationVO(mapper.selectApplication(activityId, applicationId));
    }

    /**
     * 批量审核：只处理 pending，返回实际处理条数。
     *
     * <p>注意：并发下实际条数可能小于入参条数，前端按返回值提示，不假设全部成功。
     */
    @Transactional
    public int batchReview(long activityId, ApplicationReviewRequest req) {
        require(activityId);
        if (req == null || req.getIds() == null || req.getIds().isEmpty()) {
            throw BizException.invalidParam("请先勾选报名商家");
        }
        String decision = normalizeDecision(req.getDecision());
        String note = req.getNote() == null ? "" : req.getNote().trim();
        if (note.length() > NOTE_MAX) {
            throw BizException.invalidParam("审核意见不能超过 " + NOTE_MAX + " 个字");
        }
        List<Long> ids = new ArrayList<>(new LinkedHashSet<>(req.getIds()));
        int affected = mapper.batchReview(activityId, ids, decision,
                note.isEmpty() ? (APP_APPROVED.equals(decision) ? "批量通过" : "批量驳回") : note,
                LocalDateTime.now());

        Map<String, Object> after = new LinkedHashMap<>();
        after.put("activityId", activityId);
        after.put("count", affected);
        after.put("status", decision);
        auditLogger.logBestEffort("activity.application.batch-review", "activity_application",
                String.valueOf(activityId), null, after);

        return affected;
    }

    /* ============================================================
     * 效果回收
     * ============================================================ */

    /** 回收效果：仅进行中可回收；回收即结束（页面既有行为）。 */
    @Transactional
    public ActivityVO collectResult(long activityId, ActivityResultRequest req) {
        ActivityRow act = require(activityId);
        if (!ONLINE.equals(act.getStatus())) {
            throw new BizException(ErrorCode.CONFLICT, "仅进行中的活动可回收效果");
        }
        if (req == null) {
            throw BizException.invalidParam("请求体不能为空");
        }
        BigDecimal gmv = req.getGmv() == null ? BigDecimal.ZERO : req.getGmv();
        if (gmv.signum() < 0) {
            throw BizException.invalidParam("GMV 不能为负数");
        }
        int orders = req.getOrderCount() == null ? 0 : req.getOrderCount();
        int buyers = req.getBuyerCount() == null ? 0 : req.getBuyerCount();
        if (orders < 0 || buyers < 0) {
            throw BizException.invalidParam("订单数 / 买家数不能为负数");
        }
        if (buyers > orders) {
            throw BizException.invalidParam("买家数不能大于订单数");
        }
        String note = req.getNote() == null ? "" : req.getNote().trim();
        if (note.length() > NOTE_MAX) {
            throw BizException.invalidParam("复盘说明不能超过 " + NOTE_MAX + " 个字");
        }

        ResultRow row = new ResultRow();
        row.setActivityId(activityId);
        row.setGmv(gmv);
        row.setOrderCount(orders);
        row.setBuyerCount(buyers);
        row.setNote(note);
        mapper.upsertResult(row);

        int affected = mapper.updateStatus(activityId, ONLINE, ENDED);
        if (affected == 0) {
            throw new BizException(ErrorCode.CONFLICT, "活动状态已变化，请刷新后重试");
        }

        Map<String, Object> before = snapshot(activityId, act.getActivityNo(), act.getStatus());
        Map<String, Object> after = snapshot(activityId, act.getActivityNo(), ENDED);
        after.put("gmv", gmv);
        after.put("orderCount", orders);
        after.put("buyerCount", buyers);
        auditLogger.logBestEffort("activity.result.collect", "activity_result",
                act.getActivityNo(), before, after);

        return detail(activityId);
    }

    /* ============================================================
     * 内部
     * ============================================================ */

    private ActivityRow require(long id) {
        ActivityRow row = mapper.selectById(id);
        if (row == null) {
            throw BizException.notFound("活动");
        }
        return row;
    }

    private ActivityRow validateAndBuild(ActivitySaveRequest req, ActivityRow cur) {
        if (req == null) {
            throw BizException.invalidParam("请求体不能为空");
        }
        String title = req.getTitle() == null ? "" : req.getTitle().trim();
        if (title.isEmpty()) {
            throw BizException.invalidParam("请填写活动名称");
        }
        if (title.length() > TITLE_MAX) {
            throw BizException.invalidParam("活动名称不能超过 " + TITLE_MAX + " 个字");
        }
        String type = normalizeEnum(req.getActivityType(), TYPES, "活动类型", false);
        if (type == null) {
            type = cur == null ? "discount" : cur.getActivityType();
        }
        String desc = req.getDescription() == null ? "" : req.getDescription().trim();
        if (desc.length() > DESC_MAX) {
            throw BizException.invalidParam("活动说明不能超过 " + DESC_MAX + " 个字");
        }
        String banner = req.getBannerKey() == null ? "" : req.getBannerKey().trim();
        if (banner.length() > BANNER_MAX) {
            throw BizException.invalidParam("横幅 key 过长");
        }

        LocalDateTime startsAt = ContentTimes.parse(req.getStartsAt(), "开始时间", false);
        LocalDateTime endsAt = ContentTimes.parse(req.getEndsAt(), "结束时间", true);
        if (startsAt == null || endsAt == null) {
            throw BizException.invalidParam("请选择活动起止时间");
        }
        if (!endsAt.isAfter(startsAt)) {
            throw BizException.invalidParam("结束时间需晚于开始时间");
        }

        int slots = req.getSlots() == null ? 0 : req.getSlots();
        if (slots < 0) {
            throw BizException.invalidParam("报名席位需为大于 0 的整数");
        }
        BigDecimal minDiscount = req.getMinDiscount() == null ? BigDecimal.ZERO : req.getMinDiscount();
        validateDiscount(minDiscount);

        ActivityRow row = new ActivityRow();
        row.setTitle(title);
        row.setActivityType(type);
        row.setDescription(desc);
        row.setBannerKey(banner);
        row.setStartsAt(startsAt);
        row.setEndsAt(endsAt);
        row.setSlots(slots);
        row.setMinDiscount(minDiscount);
        return row;
    }

    /** 让利/折扣取值：库语义为 0–1 的比率（0.90 = 9 折），0 表示不限。 */
    private static void validateDiscount(BigDecimal value) {
        if (value.signum() < 0) {
            throw BizException.invalidParam("折扣不能为负数");
        }
        if (value.compareTo(BigDecimal.ONE) > 0) {
            throw BizException.invalidParam("折扣请按库语义传 0–1 的比率（0.90 表示 9 折）");
        }
    }

    private static String normalizeDecision(String raw) {
        if (raw == null || raw.isBlank()) {
            throw BizException.invalidParam("decision 只能是 approved 或 rejected");
        }
        String s = raw.trim().toLowerCase();
        if (!APP_APPROVED.equals(s) && !APP_REJECTED.equals(s)) {
            throw BizException.invalidParam("decision 只能是 approved 或 rejected");
        }
        return s;
    }

    private static boolean isLegalEdge(String from, String to) {
        if (DRAFT.equals(from)) {
            return ENROLLING.equals(to);
        }
        if (ENROLLING.equals(from)) {
            return ONLINE.equals(to);
        }
        if (ONLINE.equals(from)) {
            return ENDED.equals(to);
        }
        return false; // ended 是终态
    }

    private static String statusText(String status) {
        if (DRAFT.equals(status)) {
            return "筹备中";
        }
        if (ENROLLING.equals(status)) {
            return "报名中";
        }
        if (ONLINE.equals(status)) {
            return "进行中";
        }
        if (ENDED.equals(status)) {
            return "已结束";
        }
        return String.valueOf(status);
    }

    private static String normalizeEnum(String raw, Set<String> allowed, String field, boolean allowAll) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String s = raw.trim().toLowerCase();
        if (allowAll && "all".equals(s)) {
            return null;
        }
        if (!allowed.contains(s)) {
            throw BizException.invalidParam(field + "取值不合法：" + raw);
        }
        return s;
    }

    private Map<String, Object> buildStats(long total) {
        Map<String, Object> stats = new LinkedHashMap<>();
        stats.put("draft", 0);
        stats.put("enrolling", 0);
        stats.put("online", 0);
        stats.put("ended", 0);
        for (StatusCount sc : mapper.countByStatus()) {
            if (sc == null || sc.getStatus() == null) {
                continue;
            }
            stats.put(sc.getStatus(), sc.getCnt() == null ? 0 : sc.getCnt());
        }
        stats.put("total", total);
        stats.put("pendingApplications", mapper.countPendingApplications());
        return stats;
    }

    private static Map<String, Object> snapshot(long id, String activityNo, String status) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", id);
        m.put("activityNo", activityNo);
        m.put("status", status);
        return m;
    }

    private ActivityVO toVO(ActivityRow row, boolean withDetail) {
        ActivityVO vo = new ActivityVO();
        vo.setId(row.getId());
        vo.setActivityNo(row.getActivityNo());
        vo.setTitle(row.getTitle());
        vo.setActivityType(row.getActivityType());
        vo.setDescription(row.getDescription());
        vo.setBannerKey(row.getBannerKey());
        vo.setStartsAt(row.getStartsAt());
        vo.setEndsAt(row.getEndsAt());
        vo.setStatus(row.getStatus());
        vo.setSlots(row.getSlots());
        vo.setMinDiscount(row.getMinDiscount());
        vo.setCreatedAt(row.getCreatedAt());

        int total = mapper.countApplications(row.getId());
        int approved = mapper.countApprovedApplications(row.getId());
        vo.setApplicationCount(total);
        vo.setApprovedCount(approved);

        if (!withDetail) {
            vo.setPendingCount(null);
            return vo;
        }

        List<ApplicationRow> apps = mapper.selectApplications(row.getId());
        List<ActivityApplicationVO> appVOs = new ArrayList<>(apps.size());
        int pending = 0;
        for (ApplicationRow app : apps) {
            if (APP_PENDING.equals(app.getStatus())) {
                pending++;
            }
            appVOs.add(toApplicationVO(app));
        }
        vo.setApplications(appVOs);
        vo.setPendingCount(pending);

        ResultRow result = mapper.selectResult(row.getId());
        if (result != null) {
            ActivityResultVO rv = new ActivityResultVO();
            rv.setGmv(result.getGmv());
            rv.setOrderCount(result.getOrderCount());
            rv.setBuyerCount(result.getBuyerCount());
            rv.setNote(result.getNote());
            rv.setCollectedAt(result.getCollectedAt());
            vo.setResult(rv);
        }
        return vo;
    }

    private static ActivityApplicationVO toApplicationVO(ApplicationRow row) {
        ActivityApplicationVO vo = new ActivityApplicationVO();
        vo.setId(row.getId());
        vo.setShopId(row.getShopId());
        vo.setShopName(row.getShopName());
        vo.setShopNo(row.getShopNo());
        vo.setStatus(row.getStatus());
        vo.setWorksCount(row.getWorksCount());
        vo.setDiscount(row.getDiscount());
        vo.setReviewNote(row.getReviewNote());
        vo.setAppliedAt(row.getAppliedAt());
        vo.setReviewedAt(row.getReviewedAt());
        return vo;
    }
}
