package com.zhichi.zhichibackend.module.admin.service;

import com.zhichi.zhichibackend.common.api.PageResult;
import com.zhichi.zhichibackend.common.audit.AdminOperationLogger;
import com.zhichi.zhichibackend.common.auth.Identity;
import com.zhichi.zhichibackend.common.exception.BizException;
import com.zhichi.zhichibackend.common.exception.ErrorCode;
import com.zhichi.zhichibackend.module.admin.dto.ProductAuditQuery;
import com.zhichi.zhichibackend.module.admin.dto.ProductAuditRequest;
import com.zhichi.zhichibackend.module.product.mapper.ProductWriteMapper;
import com.zhichi.zhichibackend.module.product.service.ProductManageService;
import com.zhichi.zhichibackend.module.product.vo.ProductManageVO;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 平台商品审核（P3）。
 *
 * <p><b>职责边界</b>：只做"待审 → 通过 / 驳回"。商家侧的草稿、提审、下架、软删仍归
 * {@link ProductManageService}；C 端可见性仍由 {@code ProductQueryService} 的
 * {@code status='on_sale'} 过滤决定——因此"审核通过后 C 端立刻可见"不需要额外同步动作。
 *
 * <p><b>状态机（唯一入口）</b>
 * <pre>
 *   pending ──approve──▶ on_sale     （published_at 首次置位，保留历史首次上架时间）
 *      └────reject───▶ rejected      （note 必填，作为商家看到的驳回原因）
 * </pre>
 * 其它源状态一律 409：{@code draft} 未经提审不能直接上架，{@code off_shelf} 必须由商家重新提审，
 * 已经 {@code on_sale} / {@code rejected} 的不能重复审核。
 *
 * <p><b>并发</b>：{@code SELECT ... FOR UPDATE} 行锁 + {@code UPDATE ... AND status='pending'}
 * 源状态谓词双保险。两个管理员同时点"通过"时，第二个要么在锁上等待后读到 on_sale → 409，
 * 要么更新影响 0 行 → 409，绝不会出现"通过两次"或"通过后再被驳回覆盖"。
 *
 * <p><b>留痕</b>：每次审核写两处——{@code product_review_status_log}（业务流转，商家可见）
 * 与 {@code admin_operation_log}（{@code product.audit}，{@code logRequired}，写失败即回滚）。
 * 这是总控计划 §5.6 对 {@code product.audit} 的硬性要求，不允许降级为 best-effort。
 */
@Service
public class ProductAuditService {

    private static final Logger log = LoggerFactory.getLogger(ProductAuditService.class);

    private static final String STATUS_DRAFT = ProductManageService.STATUS_DRAFT;
    private static final String STATUS_PENDING = ProductManageService.STATUS_PENDING;
    private static final String STATUS_ON_SALE = ProductManageService.STATUS_ON_SALE;
    private static final String STATUS_OFF_SHELF = ProductManageService.STATUS_OFF_SHELF;
    private static final String STATUS_REJECTED = ProductManageService.STATUS_REJECTED;

    /** 合法状态筛选值：与库注释的五个取值严格一致，不接受别名。 */
    private static final Set<String> ALL_STATUS = Set.of(
            STATUS_DRAFT, STATUS_PENDING, STATUS_ON_SALE, STATUS_OFF_SHELF, STATUS_REJECTED);

    private static final Map<String, String> STATUS_TEXT = new LinkedHashMap<>();

    static {
        STATUS_TEXT.put(STATUS_DRAFT, "草稿");
        STATUS_TEXT.put(STATUS_PENDING, "待审核");
        STATUS_TEXT.put(STATUS_ON_SALE, "在售");
        STATUS_TEXT.put(STATUS_OFF_SHELF, "已下架");
        STATUS_TEXT.put(STATUS_REJECTED, "已驳回");
    }

    /** 审核动作码（总控 §5.6 唯一清单） */
    private static final String ACTION_AUDIT = "product.audit";
    private static final String TARGET_TYPE = "product";

    private final ProductWriteMapper mapper;
    private final ProductManageService manageService;
    private final AdminOperationLogger auditLogger;
    private final Identity identity;

    public ProductAuditService(ProductWriteMapper mapper,
                               ProductManageService manageService,
                               AdminOperationLogger auditLogger,
                               Identity identity) {
        this.mapper = mapper;
        this.manageService = manageService;
        this.auditLogger = auditLogger;
        this.identity = identity;
    }

    /* ============================================================
     * 读
     * ============================================================ */

    /** 审核队列：跨店铺，支持状态 / 关键词 / 店铺筛选与分页。 */
    public PageResult<ProductManageVO> list(ProductAuditQuery query) {
        ProductAuditQuery q = query == null ? new ProductAuditQuery() : query;
        if (q.getStatus() != null && !ALL_STATUS.contains(q.getStatus())) {
            throw BizException.invalidParam("不支持的状态筛选：" + q.getStatus()
                    + "（可选 " + String.join("/", ALL_STATUS) + "）");
        }
        long total = mapper.countAudit(q.getStatus(), q.getKeyword(), q.getShopId());
        if (total == 0) {
            return PageResult.of(List.of(), 0, q.getPage(), q.getPageSize());
        }
        List<ProductWriteMapper.ManageRow> rows = mapper.selectAuditPage(
                q.getStatus(), q.getKeyword(), q.getShopId(), q.offset(), q.getPageSize());
        List<ProductManageVO> list = new ArrayList<>(rows.size());
        for (ProductWriteMapper.ManageRow row : rows) {
            // 复用商家端组装（withMedia=false 只回封面）：两边字段口径必须一致，
            // 否则会出现"商家提交的是 A，审核员看到的是 B"。
            list.add(manageService.toVO(row, false));
        }
        return PageResult.of(list, total, q.getPage(), q.getPageSize());
    }

    /** 审核详情：商品资料 + 全部媒体 + 审核历史（不做店铺归属校验）。 */
    public ProductManageVO detail(long id) {
        return manageService.detailForAdmin(id);
    }

    /* ============================================================
     * 审核决策
     * ============================================================ */

    /**
     * 审核通过 / 驳回。
     *
     * @param id  作品内部主键
     * @param req {@code decision} + {@code note}
     */
    @Transactional
    public ProductManageVO decide(long id, ProductAuditRequest req) {
        ProductAuditRequest request = req == null ? new ProductAuditRequest(null, null) : req;
        if (!request.isKnown()) {
            throw BizException.invalidParam("decision 只能是 approve（通过）或 reject（驳回）");
        }
        String note = request.note() == null ? "" : request.note().trim();
        if (note.length() > ProductAuditRequest.MAX_NOTE) {
            throw BizException.invalidParam("审核意见不能超过 " + ProductAuditRequest.MAX_NOTE + " 字");
        }
        if (request.isReject() && note.isEmpty()) {
            // 驳回原因不是"可选的备注"：商家要据此修改，空原因等于把商家卡死在驳回状态
            throw BizException.invalidParam("驳回必须填写原因");
        }

        // ① 行锁：并发审核在此串行化
        ProductWriteMapper.StatusRow locked = mapper.selectForUpdate(id);
        if (locked == null) {
            throw BizException.notFound("作品");
        }
        String from = locked.getStatus();
        if (!STATUS_PENDING.equals(from)) {
            throw conflict("只有待审核的作品可以审核，当前状态："
                    + STATUS_TEXT.getOrDefault(from, String.valueOf(from)));
        }

        String to = request.isApprove() ? STATUS_ON_SALE : STATUS_REJECTED;
        boolean fillPublished = STATUS_ON_SALE.equals(to);

        // ② 带源状态谓词的原子更新：即使锁被绕过，也不可能覆盖别人已完成的审核
        int rows = mapper.updateStatusFrom(id, STATUS_PENDING, to, LocalDateTime.now(), fillPublished);
        if (rows == 0) {
            throw conflict("作品状态已变化，请刷新后重试");
        }

        // ③ 业务流水（商家可见的"驳回原因"来源）
        String logNote = request.isApprove()
                ? (note.isEmpty() ? "审核通过" : "审核通过：" + note)
                : note;
        insertStatusLog(id, from, to, logNote);

        // ④ 管理员操作审计（logRequired：写失败即整体回滚，绝不允许"审核成功但无审计"）
        auditLogger.logRequired(ACTION_AUDIT, TARGET_TYPE, locked.getProductNo(),
                Map.of("status", from),
                auditAfter(to, note));

        log.info("商品审核 已认证 adminId={} productId={} productNo={} {} -> {}",
                identity.id(), id, locked.getProductNo(), from, to);

        return manageService.detailForAdmin(id);
    }

    /* ============================================================
     * 内部
     * ============================================================ */

    private static Map<String, Object> auditAfter(String to, String note) {
        Map<String, Object> after = new LinkedHashMap<>();
        after.put("status", to);
        if (!note.isEmpty()) {
            after.put("note", note);
        }
        return after;
    }

    private void insertStatusLog(long productId, String from, String to, String note) {
        ProductWriteMapper.StatusLog row = new ProductWriteMapper.StatusLog();
        row.setProductId(productId);
        row.setActorUserId(identity.id());
        row.setFromStatus(from);
        row.setToStatus(to);
        row.setNote(note);
        mapper.insertStatusLog(row);
    }

    private static BizException conflict(String message) {
        return new BizException(ErrorCode.CONFLICT, message);
    }
}
