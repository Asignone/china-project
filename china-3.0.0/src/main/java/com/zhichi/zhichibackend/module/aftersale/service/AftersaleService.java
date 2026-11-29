package com.zhichi.zhichibackend.module.aftersale.service;

import com.zhichi.zhichibackend.common.auth.Identity;
import com.zhichi.zhichibackend.common.auth.ShopGuard;
import com.zhichi.zhichibackend.common.exception.BizException;
import com.zhichi.zhichibackend.common.exception.ErrorCode;
import com.zhichi.zhichibackend.common.util.Dates;
import com.zhichi.zhichibackend.module.aftersale.mapper.AftersaleMapper;
import com.zhichi.zhichibackend.module.aftersale.vo.AftersaleVO;
import com.zhichi.zhichibackend.module.media.mapper.MediaObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;

/**
 * 售后服务（W6-6，**不含退款执行**）。
 *
 * <p><b>资金红线（逐条对应已批准决策）</b>：
 * <ul>
 *   <li>本服务<b>不提供</b>退款执行：{@code refunding}/{@code done} 状态、{@code refund_transaction}、
 *       {@code orders.refunded_amount}、订单 {@code refunding} 状态——按 D-07（支付未接入）与
 *       D-08/P-06（双人复核机制未设计）<b>硬阻塞</b>，任何 HTTP 入口都不得触发；</li>
 *   <li>状态流转只开放非退款边：{@code pending→agreed}（商家同意寄回）、
 *       {@code pending→rejected}、{@code agreed→rejected}（商家驳回）；</li>
 *   <li>商家「同意」仅核定金额（{@code approved_amount}），<b>不产生退款</b>——退款由未来
 *       双人复核 + step-up 的独立入口驱动。</li>
 * </ul>
 *
 * <p><b>权限边界</b>：
 * <ul>
 *   <li>申请/详情/列表：买家只能看/建自己的单（归属取库，不看请求体）；</li>
 *   <li>商家只能看/审自己店铺的单（{@link ShopGuard#myShopIds} 判定）；</li>
 *   <li>平台（admin）可看全部、不参与退款（退款需独立审批）。</li>
 * </ul>
 *
 * <p><b>同一订单行仅一张未结案售后单</b>：预查 + {@code aftersale_item} 的
 * {@code uk_aftersale_item} 唯一键 + 状态谓词三重保障。
 */
@Service
public class AftersaleService {

    private static final Logger log = LoggerFactory.getLogger(AftersaleService.class);

    private static final Set<String> APPLICABLE_ORDER_STATUS = Set.of("paid", "shipped", "completed");
    private static final Set<String> TYPES = Set.of("refundOnly", "returnRefund", "exchange");
    private static final Set<String> ALLOWED_FIELDS = Set.of(
            "order_no", "type", "reason", "desc", "imgs", "amount");
    private static final Set<String> ALLOWED_STATUS_FIELDS = Set.of("to", "note", "approved_amount");
    /** 状态流转白名单（SQL 层另有同样白名单兜底）。 */
    private static final Set<String> NON_REFUND_TARGETS = Set.of("agreed", "rejected");

    private static final int MAX_REASON = 64;
    private static final int MAX_DESC = 512;
    private static final int MAX_IMGS = 6;
    private static final int MAX_NOTE = 255;

    private static final Map<String, String> TYPE_TEXT = Map.of(
            "refundOnly", "仅退款",
            "returnRefund", "退货退款",
            "exchange", "换货");

    private static final Map<String, String> STATUS_TEXT = Map.of(
            "pending", "待商家处理",
            "agreed", "商家已同意 · 待寄回",
            "inspecting", "平台验货中",
            "refunding", "退款中",
            "done", "售后完成",
            "rejected", "商家已驳回",
            "closed", "已关闭");

    private static final DateTimeFormatter NO_STAMP = DateTimeFormatter.ofPattern("yyMMddHHmmss");

    private final AftersaleMapper mapper;
    private final MediaObjectMapper mediaMapper;
    private final Identity identity;
    private final ShopGuard shopGuard;

    public AftersaleService(AftersaleMapper mapper,
                            MediaObjectMapper mediaMapper,
                            Identity identity,
                            ShopGuard shopGuard) {
        this.mapper = mapper;
        this.mediaMapper = mediaMapper;
        this.identity = identity;
        this.shopGuard = shopGuard;
    }

    /* ============================================================
     * 1. 申请
     * ============================================================ */

    @Transactional
    public AftersaleVO create(long buyerId, Map<String, Object> body) {
        if (body == null || body.isEmpty()) {
            throw BizException.invalidParam("请求体不能为空");
        }
        for (String key : body.keySet()) {
            if (!ALLOWED_FIELDS.contains(key)) {
                throw BizException.invalidParam("不支持的字段：" + key);
            }
        }

        String orderNo = requireString(body.get("order_no"), "order_no", 32);
        String type = requireType(body.get("type"));
        String reason = optionalString(body.get("reason"), MAX_REASON, "reason");
        String desc = optionalString(body.get("desc"), MAX_DESC, "desc");
        List<String> imgs = requireImgs(buyerId, body.get("imgs"));
        BigDecimal requestedAmount = requireAmount(body.get("amount"));

        AftersaleMapper.OrderRow order = mapper.selectOrderForAftersale(orderNo);
        if (order == null || order.getBuyerUserId() == null || order.getBuyerUserId() != buyerId) {
            throw BizException.notFound("订单");
        }
        if (!APPLICABLE_ORDER_STATUS.contains(order.getStatus())) {
            throw new BizException(ErrorCode.CONFLICT, "该订单当前状态不支持申请售后");
        }

        // 定位订单商品行：售后按订单行维度落明细
        List<AftersaleMapper.ItemRow> items = mapper.selectOrderItems(order.getId());
        if (items.isEmpty()) {
            throw BizException.notFound("订单商品行");
        }

        // 金额 ≤ 实付（退回金额不得超过实付，防止退款超额）
        BigDecimal paid = order.getPaidAmount() == null ? BigDecimal.ZERO : order.getPaidAmount();
        BigDecimal alreadyRefunded = order.getRefundedAmount() == null
                ? BigDecimal.ZERO : order.getRefundedAmount();
        BigDecimal refundable = paid.subtract(alreadyRefunded);
        if (requestedAmount.compareTo(BigDecimal.ZERO) < 0) {
            throw BizException.invalidParam("申请金额不能为负");
        }
        if (refundable.compareTo(BigDecimal.ZERO) < 0) {
            throw new BizException(ErrorCode.CONFLICT, "订单已退款金额异常");
        }
        if (requestedAmount.compareTo(refundable) > 0) {
            throw new BizException(ErrorCode.CONFLICT,
                    "申请金额不能超过实付可退金额 " + refundable.toPlainString());
        }

        // 同一订单行仅一张未结案售后单（预查；并发靠唯一键 + 状态谓词）
        for (AftersaleMapper.ItemRow item : items) {
            if (mapper.countOpenAftersaleByItem(item.getId()) > 0) {
                throw new BizException(ErrorCode.CONFLICT, "该订单已有处理中的售后申请");
            }
        }

        // 申请金额按行均摊（单行订单即全额；多行按金额占比分摊，简化：均摊到每行）
        BigDecimal perItem = requestedAmount.divide(BigDecimal.valueOf(items.size()), 2,
                java.math.RoundingMode.DOWN);
        BigDecimal firstAdjust = requestedAmount.subtract(
                perItem.multiply(BigDecimal.valueOf(items.size() - 1)));

        AftersaleMapper.RequestRow row = new AftersaleMapper.RequestRow();
        row.setAftersaleNo(nextNo());
        row.setOrderId(order.getId());
        row.setShopOrderId(items.get(0).getShopOrderId());
        row.setApplicantUserId(buyerId);
        row.setType(type);
        row.setReasonCode(reason);
        row.setDescription(desc);
        row.setRequestedAmount(requestedAmount);
        row.setStatus("pending");
        mapper.insertAftersale(row);
        if (row.getId() == null) {
            throw new BizException(ErrorCode.INTERNAL_ERROR, "售后单保存失败，请稍后重试");
        }

        for (int i = 0; i < items.size(); i++) {
            AftersaleMapper.ItemRow item = items.get(i);
            AftersaleMapper.ItemLineRow line = new AftersaleMapper.ItemLineRow();
            line.setAftersaleId(row.getId());
            line.setOrderItemId(item.getId());
            line.setQuantity(item.getQuantity() == null ? 1 : item.getQuantity());
            line.setRequestedAmount(i == 0 ? firstAdjust : perItem);
            mapper.insertAftersaleItem(line);
        }

        for (String key : imgs) {
            AftersaleMapper.EvidenceRow ev = new AftersaleMapper.EvidenceRow();
            ev.setAftersaleId(row.getId());
            ev.setSubmitterUserId(buyerId);
            ev.setObjectKey(key);
            ev.setMediaType("image");
            ev.setNote("");
            mapper.insertAftersaleEvidence(ev);
        }

        writeLog(row.getId(), "", "pending", buyerId, "买家提交售后申请");

        log.info("售后申请已提交 no={} orderNo={} buyer={} type={} amount={}",
                row.getAftersaleNo(), orderNo, buyerId, type, requestedAmount);

        // 审计：售后申请是买家（C 端）发起的资金前置动作。按 D-05，C 端动作的审计载体应是
        // 「独立用户操作日志表」（尚未授权建表），不得塞进语义为"后台操作审计"的 admin_operation_log。
        // 本阶段仅落业务流水 aftersale_status_log（含 actor_user_id + note），用户日志表落地后再补。
        return toVO(mapper.selectByNo(row.getAftersaleNo()));
    }

    /* ============================================================
     * 2. 读（买家 / 商家 / 平台三视角）
     * ============================================================ */

    public List<AftersaleVO> list(String orderNo) {
        long userId = identity.id();
        List<AftersaleMapper.RequestRow> rows;
        if (identity.hasRole("admin")) {
            rows = mapper.selectAll();
        } else if (isSeller()) {
            rows = mapper.selectByShop(new ArrayList<>(shopGuard.myShopIds()));
        } else {
            rows = mapper.selectByBuyer(userId);
        }
        if (orderNo != null && !orderNo.isBlank()) {
            rows = rows.stream()
                    .filter(r -> orderNo.equals(r.getOrderNo()))
                    .toList();
        }
        List<AftersaleVO> result = new ArrayList<>(rows.size());
        for (AftersaleMapper.RequestRow row : rows) {
            result.add(toVO(row));
        }
        return result;
    }

    public AftersaleVO detail(String no) {
        AftersaleMapper.RequestRow row = mapper.selectByNo(no);
        if (row == null) {
            throw BizException.notFound("售后单");
        }
        long userId = identity.id();
        boolean buyer = row.getApplicantUserId() != null && row.getApplicantUserId() == userId;
        boolean admin = identity.hasRole("admin");
        boolean seller = isSellerOf(row);
        if (!buyer && !admin && !seller) {
            // 无归属视角一律 404，不确认存在性
            throw BizException.notFound("售后单");
        }
        return toVO(row);
    }

    /* ============================================================
     * 3. 状态流转（仅非退款边）
     * ============================================================ */

    @Transactional
    public AftersaleVO changeStatus(String no, Map<String, Object> body) {
        if (body == null || !(body.get("to") instanceof String rawTo)) {
            throw BizException.invalidParam("缺少 to（目标状态）");
        }
        String to = rawTo.trim();
        for (String key : body.keySet()) {
            if (!ALLOWED_STATUS_FIELDS.contains(key)) {
                throw BizException.invalidParam("不支持的字段：" + key);
            }
        }
        if (!NON_REFUND_TARGETS.contains(to)) {
            // 退款节点（refunding/done/inspecting/closed）一律拒绝——退款执行未授权
            throw new BizException(ErrorCode.CONFLICT,
                    "该状态流转需退款能力支持，当前不可用（退款执行待支付接入与双人复核设计）");
        }
        String note = optionalString(body.get("note"), MAX_NOTE, "note");

        AftersaleMapper.RequestRow row = mapper.selectByNoForUpdate(no);
        if (row == null) {
            throw BizException.notFound("售后单");
        }
        long userId = identity.id();
        // 只有商家或平台可流转（买家不可自审）
        boolean seller = isSellerOf(row);
        boolean admin = identity.hasRole("admin");
        if (!seller && !admin) {
            throw new BizException(ErrorCode.FORBIDDEN, "只有商家或平台可以处理售后");
        }

        // 状态机白名单（显式校验，SQL 层另有同样白名单兜底）：
        //   pending → agreed | rejected
        //   agreed  → rejected
        // 目标状态 == 当前状态（如 agreed→agreed）或当前状态已非可流转态（rejected/done/closed）→ 409
        String from = row.getStatus();
        boolean legalEdge = ("pending".equals(from) && ("agreed".equals(to) || "rejected".equals(to)))
                || ("agreed".equals(from) && "rejected".equals(to));
        if (!legalEdge) {
            throw new BizException(ErrorCode.CONFLICT, "当前状态不允许该操作");
        }

        BigDecimal approvedAmount = null;
        if ("agreed".equals(to) && body.get("approved_amount") != null) {
            approvedAmount = requireAmount(body.get("approved_amount"));
            BigDecimal requested = row.getRequestedAmount() == null
                    ? BigDecimal.ZERO : row.getRequestedAmount();
            if (approvedAmount.compareTo(BigDecimal.ZERO) < 0
                    || approvedAmount.compareTo(requested) > 0) {
                throw BizException.invalidParam("核定金额必须在 0 与申请金额之间");
            }
        } else if ("agreed".equals(to)) {
            approvedAmount = row.getRequestedAmount();
        }

        LocalDateTime resolvedAt = "rejected".equals(to) ? LocalDateTime.now() : null;

        int updated = mapper.updateStatus(row.getId(), row.getStatus(), to, approvedAmount, resolvedAt);
        if (updated == 0) {
            throw new BizException(ErrorCode.CONFLICT, "售后单状态已变化，请刷新后重试");
        }

        writeLog(row.getId(), row.getStatus(), to, userId, note);

        log.info("售后状态流转 no={} {}→{} actor={} seller={} admin={}",
                no, row.getStatus(), to, userId, seller, admin);

        // 审计：商家处理售后同样以业务流水 aftersale_status_log 留痕（actor_user_id + note）。
        // 商家是 C 端用户，不入 admin_operation_log；用户侧独立日志表（D-05）落地后再补资金动作审计。
        return toVO(mapper.selectByNo(no));
    }

    /* ============================================================
     * 内部
     * ============================================================ */

    private boolean isSeller() {
        return !shopGuard.myShopIds().isEmpty();
    }

    /** 当前用户是否是该售后单所属店铺的有效成员。 */
    private boolean isSellerOf(AftersaleMapper.RequestRow row) {
        if (row == null || row.getShopId() == null) {
            return false;
        }
        return shopGuard.myShopIds().contains(row.getShopId());
    }

    private AftersaleVO toVO(AftersaleMapper.RequestRow row) {
        AftersaleVO vo = new AftersaleVO();
        vo.setNo(row.getAftersaleNo());
        vo.setOrderNo(row.getOrderNo());
        vo.setShopName(row.getShopName() == null ? "" : row.getShopName());
        vo.setType(row.getType());
        vo.setTypeText(TYPE_TEXT.getOrDefault(row.getType(), row.getType()));
        vo.setReason(row.getReasonCode() == null ? "" : row.getReasonCode());
        vo.setDesc(row.getDescription() == null ? "" : row.getDescription());
        vo.setAmount(row.getRequestedAmount());
        vo.setApprovedAmount(row.getApprovedAmount());
        vo.setStatus(row.getStatus());
        vo.setStatusText(STATUS_TEXT.getOrDefault(row.getStatus(), row.getStatus()));
        vo.setCreatedAt(Dates.minute(row.getCreatedAt()));

        List<String> imgs = new ArrayList<>();
        for (AftersaleMapper.EvidenceRow ev : mapper.selectEvidence(row.getId())) {
            imgs.add(ev.getObjectKey());
        }
        vo.setImgs(imgs);

        List<AftersaleVO.ItemVO> itemVOs = new ArrayList<>();
        for (AftersaleMapper.ItemLineRow line : mapper.selectItems(row.getId())) {
            AftersaleVO.ItemVO iv = new AftersaleVO.ItemVO();
            iv.setOrderItemId(String.valueOf(line.getOrderItemId()));
            iv.setQuantity(line.getQuantity());
            iv.setAmount(line.getRequestedAmount());
            itemVOs.add(iv);
        }
        vo.setItems(itemVOs);

        List<AftersaleVO.LogVO> logs = new ArrayList<>();
        for (AftersaleMapper.StatusLogRow logRow : mapper.selectStatusLogs(row.getId())) {
            AftersaleVO.LogVO lv = new AftersaleVO.LogVO();
            lv.setFromStatus(logRow.getFromStatus());
            lv.setToStatus(logRow.getToStatus());
            lv.setNote(logRow.getNote() == null ? "" : logRow.getNote());
            lv.setAt(Dates.minute(logRow.getCreatedAt()));
            logs.add(lv);
        }
        vo.setLogs(logs);
        return vo;
    }

    private void writeLog(long aftersaleId, String from, String to, Long actorId, String note) {
        AftersaleMapper.StatusLogRow row = new AftersaleMapper.StatusLogRow();
        row.setAftersaleId(aftersaleId);
        row.setActorUserId(actorId);
        row.setFromStatus(from == null ? "" : from);
        row.setToStatus(to);
        row.setNote(note == null ? "" : note);
        mapper.insertStatusLog(row);
    }

    private static String requireString(Object value, String field, int max) {
        if (!(value instanceof String raw)) {
            throw BizException.invalidParam("缺少 " + field);
        }
        String trimmed = raw.trim();
        if (trimmed.isEmpty()) {
            throw BizException.invalidParam("缺少 " + field);
        }
        if (trimmed.length() > max) {
            throw BizException.invalidParam(field + " 不能超过 " + max + " 个字符");
        }
        return trimmed;
    }

    private static String optionalString(Object value, int max, String field) {
        if (value == null) {
            return "";
        }
        if (!(value instanceof String raw)) {
            throw BizException.invalidParam(field + " 必须是字符串");
        }
        String trimmed = raw.trim();
        if (trimmed.length() > max) {
            throw BizException.invalidParam(field + " 不能超过 " + max + " 个字符");
        }
        return trimmed;
    }

    private static String requireType(Object value) {
        if (!(value instanceof String raw) || !TYPES.contains(raw)) {
            throw BizException.invalidParam("type 必须是 refundOnly / returnRefund / exchange");
        }
        return raw;
    }

    private static BigDecimal requireAmount(Object value) {
        if (value == null) {
            return BigDecimal.ZERO;
        }
        BigDecimal amount;
        if (value instanceof Number n) {
            amount = BigDecimal.valueOf(n.doubleValue());
        } else if (value instanceof String s && s.matches("\\d+(\\.\\d{1,2})?")) {
            amount = new BigDecimal(s);
        } else {
            throw BizException.invalidParam("amount 必须是金额数字");
        }
        return amount.setScale(2, java.math.RoundingMode.HALF_UP);
    }

    private List<String> requireImgs(long userId, Object value) {
        if (value == null) {
            return List.of();
        }
        if (!(value instanceof List<?> list)) {
            throw BizException.invalidParam("imgs 必须是数组");
        }
        if (list.size() > MAX_IMGS) {
            throw BizException.invalidParam("最多上传 " + MAX_IMGS + " 张凭证");
        }
        Set<String> ordered = new LinkedHashSet<>();
        for (Object o : list) {
            if (!(o instanceof String key) || key.isBlank()) {
                throw BizException.invalidParam("凭证 key 必须是非空字符串");
            }
            String trimmed = key.trim();
            if (trimmed.length() > 512) {
                throw BizException.invalidParam("凭证 key 过长");
            }
            if (!ordered.add(trimmed)) {
                throw BizException.invalidParam("凭证重复：" + trimmed);
            }
        }
        if (ordered.isEmpty()) {
            return List.of();
        }
        Map<String, MediaObjectMapper.MediaObjectRow> found = new HashMap<>();
        for (MediaObjectMapper.MediaObjectRow row : mediaMapper.selectByKeys(ordered)) {
            found.put(row.getObjectKey(), row);
        }
        for (String key : ordered) {
            MediaObjectMapper.MediaObjectRow row = found.get(key);
            if (row == null) {
                throw BizException.invalidParam("凭证不存在或已删除：" + key);
            }
            if (row.getOwnerUserId() == null || row.getOwnerUserId() != userId) {
                throw BizException.invalidParam("只能使用本人上传的凭证");
            }
            if (!"aftersale".equals(row.getScope())) {
                throw BizException.invalidParam("凭证必须是售后素材（scope=aftersale）");
            }
        }
        return new ArrayList<>(ordered);
    }

    private String nextNo() {
        return "AS" + LocalDateTime.now().format(NO_STAMP)
                + String.format("%04d", ThreadLocalRandom.current().nextInt(10000));
    }
}
