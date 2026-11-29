package com.zhichi.zhichibackend.module.admin.service;

import com.zhichi.zhichibackend.common.api.PageResult;
import com.zhichi.zhichibackend.common.audit.AdminOperationLogger;
import com.zhichi.zhichibackend.common.auth.Identity;
import com.zhichi.zhichibackend.common.exception.BizException;
import com.zhichi.zhichibackend.common.exception.ErrorCode;
import com.zhichi.zhichibackend.module.admin.dto.QualificationReviewRequest;
import com.zhichi.zhichibackend.module.admin.dto.ShopAuditQuery;
import com.zhichi.zhichibackend.module.admin.dto.ShopStatusRequest;
import com.zhichi.zhichibackend.module.admin.mapper.AdminShopAuditMapper;
import com.zhichi.zhichibackend.module.admin.vo.AdminQualificationVO;
import com.zhichi.zhichibackend.module.admin.vo.AdminShopVO;
import com.zhichi.zhichibackend.module.media.service.MediaUrlResolver;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 店铺审核与资质审核（P3 · 店铺与匠人审核）。
 *
 * <p><b>店铺状态机（本类唯一入口）</b>
 * <pre>
 *   pending   ──approve──▶ active        （入驻审核通过后才可能建店，此边用于历史 pending 店）
 *   active    ──suspend──▶ suspended     （暂停经营）
 *   suspended ──resume───▶ active        （恢复经营）
 * </pre>
 * 其它组合一律 409/40901。{@code closed}（关店）<b>本轮不开放</b>：
 * {@code shop_audit_log.action} 的列注释没有"关店"动作码，且关店要连带决定
 * "作品是否下架、店主是否保留 artisan 角色"，属业务规则变更，须负责人决策。
 *
 * <p><b>为什么不改读侧 SQL</b>：{@code shop.status} 的可读性由既有 C 端查询决定
 * （非 active 视为无店）。本轮只改数据，不动 {@code ShopQueryMapper}/{@code ShopMapper}——
 * 总控 Q03「店铺 status 与商品可见性未联动」仍是待决策项，不得顺手"修好"。
 *
 * <p><b>留痕</b>：状态变更写两处——{@code shop_audit_log}（业务流转，店主侧可解释）
 * 与 {@code admin_operation_log}（{@code shop.status.change}，{@code logRequired}）；
 * 资质审核写 {@code admin_operation_log}（{@code shop.qualification.review}，{@code logRequired}），
 * 且资质本身就带 {@code reviewed_by/reviewed_at/review_note} 三列，不再重复写业务流水表。
 */
@Service
public class ShopAuditService {

    private static final Logger log = LoggerFactory.getLogger(ShopAuditService.class);

    static final String STATUS_PENDING = "pending";
    static final String STATUS_ACTIVE = "active";
    static final String STATUS_SUSPENDED = "suspended";
    static final String STATUS_CLOSED = "closed";

    static final String DOC_PENDING = "pending";
    static final String DOC_PASSED = "passed";
    static final String DOC_REJECTED = "rejected";

    /** 列注释允许的业务动作码（approve / reject / suspend / resume / annual_review），本轮只用前四中的三个 */
    static final String ACTION_APPROVE = "approve";
    static final String ACTION_SUSPEND = "suspend";
    static final String ACTION_RESUME = "resume";

    private static final String AUDIT_SHOP_STATUS = "shop.status.change";
    private static final String AUDIT_QUALIFICATION = "shop.qualification.review";

    private static final Set<String> SHOP_STATUSES = new LinkedHashSet<>(
            List.of(STATUS_PENDING, STATUS_ACTIVE, STATUS_SUSPENDED, STATUS_CLOSED));

    private static final Map<String, String> STATUS_TEXT = Map.of(
            STATUS_PENDING, "待审核",
            STATUS_ACTIVE, "正常",
            STATUS_SUSPENDED, "已暂停",
            STATUS_CLOSED, "已关闭");

    private static final Map<String, String> DOC_TYPE_TEXT = Map.of(
            "license", "营业执照",
            "artisan_cert", "匠人认证",
            "trademark", "商标",
            "other", "其他");

    private static final Map<String, String> DOC_STATUS_TEXT = Map.of(
            DOC_PENDING, "待审核",
            DOC_PASSED, "已通过",
            DOC_REJECTED, "已驳回");

    /** 到期预警窗口（与小程序 admin-shops 的 90 天口径一致） */
    private static final int EXPIRING_DAYS = 90;

    private static final int MAX_NOTE = 512;

    private final AdminShopAuditMapper mapper;
    private final AdminOperationLogger auditLogger;
    private final MediaUrlResolver mediaUrlResolver;
    private final Identity identity;

    public ShopAuditService(AdminShopAuditMapper mapper,
                            AdminOperationLogger auditLogger,
                            MediaUrlResolver mediaUrlResolver,
                            Identity identity) {
        this.mapper = mapper;
        this.auditLogger = auditLogger;
        this.mediaUrlResolver = mediaUrlResolver;
        this.identity = identity;
    }

    /* ============================================================
     * 读
     * ============================================================ */

    /** 店铺队列：全部状态 + 可选测试店筛选。 */
    public PageResult<AdminShopVO> list(ShopAuditQuery query) {
        ShopAuditQuery q = query == null ? new ShopAuditQuery() : query;
        if (q.getStatus() != null && !SHOP_STATUSES.contains(q.getStatus())) {
            throw BizException.invalidParam("不支持的店铺状态：" + q.getStatus()
                    + "（可选 " + String.join("/", SHOP_STATUSES) + "）");
        }
        long total = mapper.countShops(q.getStatus(), q.getKeyword(), q.getIsTest());
        if (total == 0) {
            return PageResult.of(List.of(), 0, q.getPage(), q.getPageSize());
        }
        List<AdminShopAuditMapper.ShopAdminRow> rows =
                mapper.selectShops(q.getStatus(), q.getKeyword(), q.getIsTest(), q.offset(), q.getPageSize());
        List<AdminShopVO> list = new ArrayList<>(rows.size());
        for (AdminShopAuditMapper.ShopAdminRow row : rows) {
            list.add(toVO(row));
        }
        return PageResult.of(list, total, q.getPage(), q.getPageSize());
    }

    /** 某店铺的资质文件列表（含已审）。店铺不存在 → 404。 */
    public List<AdminQualificationVO> qualifications(long shopId) {
        requireShop(shopId);
        List<AdminShopAuditMapper.QualificationRow> rows = mapper.selectQualifications(shopId);
        List<AdminQualificationVO> result = new ArrayList<>(rows.size());
        for (AdminShopAuditMapper.QualificationRow row : rows) {
            result.add(toVO(row));
        }
        return result;
    }

    /* ============================================================
     * 店铺状态变更
     * ============================================================ */

    /**
     * 店铺状态变更（active / suspended）。
     *
     * @param shopId 店铺主键
     * @param req    {@code to} + {@code note}
     * @return 变更后的完整店铺对象
     */
    @Transactional
    public AdminShopVO changeStatus(long shopId, ShopStatusRequest req) {
        ShopStatusRequest request = req == null ? new ShopStatusRequest(null, null) : req;
        String to = normalizeTarget(request.to());
        String note = trimToEmpty(request.note());
        if (note.length() > MAX_NOTE) {
            throw BizException.invalidParam("备注不能超过 " + MAX_NOTE + " 字");
        }

        // ① 锁行：并发改状态在此串行化
        AdminShopAuditMapper.ShopStatusRow locked = mapper.selectShopForUpdate(shopId);
        if (locked == null) {
            throw BizException.notFound("店铺");
        }
        String from = locked.getStatus();
        String action = resolveAction(from, to);

        // ② 带源状态谓词的更新
        int rows = mapper.updateShopStatus(shopId, from, to);
        if (rows == 0) {
            throw new BizException(ErrorCode.CONFLICT, "店铺状态已变化，请刷新后重试");
        }

        // ③ 业务流水（shop_audit_log，动作码必须在列注释白名单内）
        mapper.insertShopAuditLog(shopId, identity.id(), action, from, to, note);

        // ④ 管理审计（logRequired：写失败即整体回滚）
        Map<String, Object> before = new LinkedHashMap<>();
        before.put("status", from);
        Map<String, Object> after = new LinkedHashMap<>();
        after.put("status", to);
        after.put("action", action);
        if (!note.isEmpty()) {
            after.put("note", note);
        }
        auditLogger.logRequired(AUDIT_SHOP_STATUS, "shop", locked.getShopNo(), before, after);

        log.info("店铺状态变更 adminId={} shopNo={} {} -> {}（{}）",
                identity.id(), locked.getShopNo(), from, to, action);

        return toVO(requireShop(shopId));
    }

    /**
     * 目标状态白名单 + 不开放 closed 的显式拒绝。
     *
     * <p>拒绝 closed 而不是静默忽略：调用方必须知道"这个动作平台还没定义完"，
     * 否则会以为关店成功。
     */
    private String normalizeTarget(String to) {
        if (to == null) {
            throw BizException.invalidParam("to 不能为空（可选 active / suspended）");
        }
        if (STATUS_CLOSED.equals(to)) {
            throw BizException.invalidParam(
                    "本轮不开放关店（closed）：缺 shop_audit_log 动作码，且作品下架/角色回收规则待负责人决策");
        }
        if (!STATUS_ACTIVE.equals(to) && !STATUS_SUSPENDED.equals(to)) {
            throw BizException.invalidParam("to 只能是 active 或 suspended");
        }
        return to;
    }

    /** 源状态 → 目标状态 → 业务动作码；非法组合 409。 */
    private static String resolveAction(String from, String to) {
        if (STATUS_PENDING.equals(from) && STATUS_ACTIVE.equals(to)) {
            return ACTION_APPROVE;
        }
        if (STATUS_ACTIVE.equals(from) && STATUS_SUSPENDED.equals(to)) {
            return ACTION_SUSPEND;
        }
        if (STATUS_SUSPENDED.equals(from) && STATUS_ACTIVE.equals(to)) {
            return ACTION_RESUME;
        }
        throw new BizException(ErrorCode.CONFLICT,
                "当前状态[" + STATUS_TEXT.getOrDefault(from, String.valueOf(from))
                        + "]不允许变更为[" + STATUS_TEXT.getOrDefault(to, to) + "]");
    }

    /* ============================================================
     * 资质审核
     * ============================================================ */

    /**
     * 资质文件审核（passed / rejected）。
     *
     * <p>约束与商品审核同款：只有 {@code pending} 可审；驳回必须给原因；
     * 行锁 + 源状态谓词双保险，并发只有一个成功。
     *
     * @param shopId 店铺主键（与 docId 一起做归属，防止跨店审核）
     * @param docId  资质文件主键
     */
    @Transactional
    public AdminQualificationVO reviewQualification(long shopId, long docId, QualificationReviewRequest req) {
        QualificationReviewRequest request = req == null
                ? new QualificationReviewRequest(null, null) : req;
        if (!request.isKnown()) {
            throw BizException.invalidParam("decision 只能是 passed（通过）或 rejected（驳回）");
        }
        String note = trimToEmpty(request.note());
        if (note.length() > QualificationReviewRequest.MAX_NOTE) {
            throw BizException.invalidParam("审核意见不能超过 " + QualificationReviewRequest.MAX_NOTE + " 字");
        }
        if (request.isRejected() && note.isEmpty()) {
            throw BizException.invalidParam("驳回必须填写原因");
        }

        // 归属：docId 必须属于该店铺（SQL 层再绑一次 shop_id）
        AdminShopAuditMapper.QualificationRow locked = mapper.selectQualificationForUpdate(shopId, docId);
        if (locked == null) {
            throw BizException.notFound("资质文件");
        }
        if (!DOC_PENDING.equals(locked.getReviewStatus())) {
            throw new BizException(ErrorCode.CONFLICT,
                    "只有待审核的资质可以审核，当前状态："
                            + DOC_STATUS_TEXT.getOrDefault(locked.getReviewStatus(), locked.getReviewStatus()));
        }

        String to = request.isPassed() ? DOC_PASSED : DOC_REJECTED;
        int rows = mapper.updateQualificationReview(docId, to, identity.id(), note);
        if (rows == 0) {
            throw new BizException(ErrorCode.CONFLICT, "资质状态已变化，请刷新后重试");
        }

        Map<String, Object> before = new LinkedHashMap<>();
        before.put("reviewStatus", DOC_PENDING);
        before.put("shopId", shopId);
        Map<String, Object> after = new LinkedHashMap<>();
        after.put("reviewStatus", to);
        if (!note.isEmpty()) {
            after.put("note", note);
        }
        auditLogger.logRequired(AUDIT_QUALIFICATION, "shop_qualification_document",
                String.valueOf(docId), before, after);

        log.info("资质审核 adminId={} shopId={} docId={} {} -> {}",
                identity.id(), shopId, docId, DOC_PENDING, to);

        // ⑤ 回读后再返回（W6-0.3 修复）
        //
        // 不能拿 locked 手工 setStatus/setReviewedBy 后直接 toVO：
        // reviewed_at 由数据库 CURRENT_TIMESTAMP(3) 生成，应用侧没有这个值，
        // 手工填 now() 会与库里的时间差几毫秒（甚至跨秒），客户端拿到的时间和后续查询不一致。
        // 与本类 changeStatus 的 toVO(requireShop(shopId)) 保持同一做法：结果以库为准。
        //
        // 复用 selectQualificationForUpdate 而不是新加一个查询：同一事务已持有该行锁，
        // 再取一次是当前读，拿到的一定是刚写入的值，且不增加 Mapper 方法。
        AdminShopAuditMapper.QualificationRow refreshed = mapper.selectQualificationForUpdate(shopId, docId);
        if (refreshed == null) {
            // 刚更新成功却读不到，说明数据被并发删除；抛 404 让事务回滚，避免"返回旧值"。
            throw BizException.notFound("资质文件");
        }
        return toVO(refreshed);
    }

    /* ============================================================
     * 内部
     * ============================================================ */

    private AdminShopAuditMapper.ShopAdminRow requireShop(long shopId) {
        AdminShopAuditMapper.ShopAdminRow row = mapper.selectShop(shopId);
        if (row == null) {
            throw BizException.notFound("店铺");
        }
        return row;
    }

    private AdminShopVO toVO(AdminShopAuditMapper.ShopAdminRow row) {
        AdminShopVO vo = new AdminShopVO();
        vo.setId(row.getId());
        vo.setShopNo(row.getShopNo());
        vo.setName(row.getName());
        vo.setEntityType(row.getEntityType());
        vo.setStatus(row.getStatus());
        vo.setStatusText(STATUS_TEXT.getOrDefault(row.getStatus(), row.getStatus()));
        vo.setLevelCode(row.getLevelCode());
        vo.setCity(row.getCity());
        vo.setFoundedYear(row.getFoundedYear());
        vo.setIsTest(row.getIsTest());
        vo.setOwnerUserId(row.getOwnerUserId());
        vo.setOwnerUserNo(nullToEmpty(row.getOwnerUserNo()));
        vo.setOwnerNickname(nullToEmpty(row.getOwnerNickname()));
        vo.setProductCount(row.getProductCount() == null ? 0 : row.getProductCount());
        vo.setPendingQualifications(row.getPendingQualifications() == null ? 0 : row.getPendingQualifications());
        vo.setCreatedAt(row.getCreatedAt());
        return vo;
    }

    private AdminQualificationVO toVO(AdminShopAuditMapper.QualificationRow row) {
        AdminQualificationVO vo = new AdminQualificationVO();
        vo.setId(row.getId());
        vo.setShopId(row.getShopId());
        vo.setDocumentType(row.getDocumentType());
        vo.setDocumentTypeText(DOC_TYPE_TEXT.getOrDefault(row.getDocumentType(), row.getDocumentType()));
        vo.setObjectKey(nullToEmpty(row.getObjectKey()));
        vo.setDocumentUrl(mediaUrlResolver == null ? "" : mediaUrlResolver.toUrl(row.getObjectKey()));
        vo.setDocumentNo(nullToEmpty(row.getDocumentNo()));
        vo.setValidUntil(row.getValidUntil());
        vo.setExpired(isExpired(row.getValidUntil()));
        vo.setExpiringSoon(isExpiringSoon(row.getValidUntil()));
        vo.setReviewStatus(row.getReviewStatus());
        vo.setReviewStatusText(DOC_STATUS_TEXT.getOrDefault(row.getReviewStatus(), row.getReviewStatus()));
        vo.setReviewedBy(row.getReviewedBy());
        vo.setReviewedAt(row.getReviewedAt());
        vo.setReviewNote(nullToEmpty(row.getReviewNote()));
        vo.setCreatedAt(row.getCreatedAt());
        return vo;
    }

    /** 长期有效（validUntil=null）不算过期。 */
    private static boolean isExpired(LocalDate validUntil) {
        return validUntil != null && validUntil.isBefore(LocalDate.now());
    }

    private static boolean isExpiringSoon(LocalDate validUntil) {
        if (validUntil == null) {
            return false;
        }
        LocalDate today = LocalDate.now();
        return !validUntil.isBefore(today) && !validUntil.isAfter(today.plusDays(EXPIRING_DAYS));
    }

    private static String trimToEmpty(String v) {
        return v == null ? "" : v.trim();
    }

    private static String nullToEmpty(String v) {
        return v == null ? "" : v;
    }
}
