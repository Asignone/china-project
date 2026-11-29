package com.zhichi.zhichibackend.module.admin.service;

import com.zhichi.zhichibackend.common.api.PageResult;
import com.zhichi.zhichibackend.common.audit.AdminOperationLogger;
import com.zhichi.zhichibackend.common.auth.Identity;
import com.zhichi.zhichibackend.common.exception.BizException;
import com.zhichi.zhichibackend.module.admin.dto.AdminOrderQuery;
import com.zhichi.zhichibackend.module.admin.mapper.AdminOrderMapper;
import com.zhichi.zhichibackend.module.admin.vo.AdminOrderDetailVO;
import com.zhichi.zhichibackend.module.admin.vo.AdminOrderListItemVO;
import com.zhichi.zhichibackend.module.admin.vo.AdminOrderStatsVO;
import com.zhichi.zhichibackend.module.media.service.MediaUrlResolver;
import com.zhichi.zhichibackend.module.order.OrderStatuses;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 平台后台 · 订单与异常订单监控（P3 阶段四）。
 *
 * <p><b>边界（逐条对应任务约束）</b>：
 * <ul>
 *   <li><b>不改订单状态机</b>：本服务没有任何 {@code orders.status} 写语句。
 *       后台判单只看、只打标、只留备注；状态推进仍由买家的取消、商家的发货、
 *       支付流程的 paid 驱动（{@code OrderService} 的既有三条边 + 支付回调）；</li>
 *   <li><b>不触碰金额</b>：没有改价、改运费、改已付/已退金额的能力，
 *       也没有任何退款执行入口（退款需支付接入 + 双人复核，按 D-07/D-08 阻塞）；</li>
 *   <li><b>写操作留痕</b>：打标 / 解标 / 风险备注都写 {@code admin_operation_log}，
 *       且与业务同事务（{@code logRequired}）——审计失败即业务回滚，不留"改了但没记"的状态；</li>
 *   <li><b>不返回 PII 明文</b>：不解密收件电话，不返回买家手机号。</li>
 * </ul>
 *
 * <p>权限：路由在 {@code /api/v1/admin/**} 下，角色门（{@code ROLE_ADMIN}）与
 * step-up（{@code AdminStepUpInterceptor}）由既有基础设施保证；本服务不再重复判权限，
 * 只从 {@link Identity} 取"谁操作的"用于审计。
 */
@Service
public class AdminOrderService {

    private static final Logger log = LoggerFactory.getLogger(AdminOrderService.class);

    private static final String ACTION_FLAG_ADD = "order.flag.add";
    private static final String ACTION_FLAG_CLEAR = "order.flag.clear";
    private static final String ACTION_RISK_NOTE = "order.risk.note";
    private static final String TARGET_TYPE = "order";

    /** 展示用中文；判定一律用码值。 */
    private static final Map<String, String> STATUS_TEXT = Map.of(
            "unpaid", "待付款",
            "paid", "待发货",
            "shipped", "待收货",
            "completed", "已完成",
            "cancelled", "已取消",
            "refunding", "退款中",
            "closed", "已关闭");

    /** 风控标签码白名单：与 {@code order_risk_flag.flag_code} 注释一致，外加人工复核码。 */
    private static final Set<String> FLAG_CODES = Set.of(
            "big_amount", "repeat_addr", "abnormal_logistics", "manual_review");
    private static final Set<String> RISK_LEVELS = Set.of("low", "medium", "high");
    private static final Set<String> RISK_FIELDS = Set.of("risk_level", "note");
    private static final Set<String> FLAG_FIELDS = Set.of("flag_code");
    private static final int MAX_NOTE = 512;

    private final AdminOrderMapper mapper;
    private final AdminOperationLogger auditLogger;
    private final Identity identity;
    private final MediaUrlResolver urlResolver;

    public AdminOrderService(AdminOrderMapper mapper, AdminOperationLogger auditLogger,
                             Identity identity, MediaUrlResolver urlResolver) {
        this.mapper = mapper;
        this.auditLogger = auditLogger;
        this.identity = identity;
        this.urlResolver = urlResolver;
    }

    /* ============================================================
     * 读
     * ============================================================ */

    public PageResult<AdminOrderListItemVO> list(AdminOrderQuery query) {
        LocalDateTime from = query.fromTime();
        LocalDateTime to = query.toTimeExclusive();

        long total = mapper.countOrders(query.getStatus(), query.getKeyword(), query.getShopId(),
                from, to, query.isRiskOnly());
        List<AdminOrderMapper.OrderRow> rows = mapper.selectOrders(query.getStatus(),
                query.getKeyword(), query.getShopId(), from, to, query.isRiskOnly(),
                query.offset(), query.getPageSize());

        List<AdminOrderListItemVO> list = new ArrayList<>(rows.size());
        LocalDateTime now = LocalDateTime.now();
        for (AdminOrderMapper.OrderRow row : rows) {
            list.add(toListItem(row, now));
        }
        return PageResult.of(list, total, query.getPage(), query.getPageSize());
    }

    public AdminOrderDetailVO detail(String orderNo) {
        AdminOrderMapper.OrderRow row = requireOrder(orderNo);
        LocalDateTime now = LocalDateTime.now();

        AdminOrderDetailVO vo = new AdminOrderDetailVO();
        vo.setOrderNo(row.getOrderNo());
        vo.setStatus(row.getStatus());
        vo.setStatusText(STATUS_TEXT.getOrDefault(row.getStatus(), row.getStatus()));
        vo.setBuyerUserId(row.getBuyerUserId());
        vo.setBuyerUserNo(row.getBuyerUserNo());
        vo.setBuyerNickname(row.getBuyerNickname());
        vo.setItemCount(row.getItemCount());
        vo.setGoodsAmount(row.getGoodsAmount());
        vo.setCouponDiscountAmount(row.getCouponDiscountAmount());
        vo.setShippingFee(row.getShippingFee());
        vo.setPayableAmount(row.getPayableAmount());
        vo.setPaidAmount(row.getPaidAmount());
        vo.setRefundedAmount(row.getRefundedAmount());
        vo.setBuyerNote(row.getBuyerNote());
        vo.setReceiverName(row.getReceiverName());
        vo.setReceiverProvince(row.getReceiverProvince());
        vo.setReceiverCity(row.getReceiverCity());
        vo.setReceiverDistrict(row.getReceiverDistrict());
        vo.setReceiverDetail(row.getReceiverDetail());
        vo.setPayExpireAt(row.getPayExpireAt());
        vo.setCreatedAt(row.getCreatedAt());
        vo.setPaidAt(row.getPaidAt());
        vo.setCompletedAt(row.getCompletedAt());
        vo.setCancelledAt(row.getCancelledAt());
        vo.setOverdue(isOverdue(row, now));

        long orderId = row.getId();
        vo.setItems(mapper.selectItems(orderId).stream().map(r -> {
            AdminOrderDetailVO.ItemVO item = new AdminOrderDetailVO.ItemVO();
            item.setId(r.getId());
            item.setShopOrderId(r.getShopOrderId());
            item.setProductId(r.getProductId());
            item.setProductNo(r.getProductNoSnapshot());
            item.setTitle(r.getTitleSnapshot());
            // 快照存 objectKey，后台详情同样需要可渲染地址
            item.setCover(urlResolver.toUrl(r.getCoverSnapshot()));
            item.setShopName(r.getShopNameSnapshot());
            item.setUnitPrice(r.getUnitPrice());
            item.setQuantity(r.getQuantity());
            item.setLineAmount(r.getLineAmount());
            return item;
        }).toList());

        vo.setShopOrders(mapper.selectShopOrders(orderId).stream().map(r -> {
            AdminOrderDetailVO.ShopOrderVO shop = new AdminOrderDetailVO.ShopOrderVO();
            shop.setId(r.getId());
            shop.setShopOrderNo(r.getShopOrderNo());
            shop.setShopId(r.getShopId());
            shop.setShopName(r.getShopName());
            shop.setStatus(r.getStatus());
            shop.setGoodsAmount(r.getGoodsAmount());
            shop.setDiscountAmount(r.getDiscountAmount());
            shop.setShippingFee(r.getShippingFee());
            shop.setPayableAmount(r.getPayableAmount());
            shop.setSettleStatus(r.getSettleStatus());
            shop.setTrackingNo(r.getTrackingNo());
            shop.setCarrierName(r.getCarrierName());
            shop.setShippedAt(r.getShippedAt());
            shop.setCompletedAt(r.getCompletedAt());
            shop.setCreatedAt(r.getCreatedAt());
            return shop;
        }).toList());

        vo.setLogs(mapper.selectLogs(orderId).stream().map(r -> {
            AdminOrderDetailVO.LogVO item = new AdminOrderDetailVO.LogVO();
            item.setId(r.getId());
            item.setFromStatus(r.getFromStatus());
            item.setToStatus(r.getToStatus());
            item.setActorType(r.getActorType());
            item.setActorId(r.getActorId());
            item.setNote(r.getNote());
            item.setCreatedAt(r.getCreatedAt());
            return item;
        }).toList());

        vo.setFlags(mapper.selectFlags(orderId).stream().map(r -> {
            AdminOrderDetailVO.FlagVO item = new AdminOrderDetailVO.FlagVO();
            item.setId(r.getId());
            item.setFlagCode(r.getFlagCode());
            item.setSource(r.getSource());
            item.setCreatedAt(r.getCreatedAt());
            item.setClearedAt(r.getClearedAt());
            return item;
        }).toList());

        AdminOrderMapper.RiskRow risk = mapper.selectRisk(orderId);
        if (risk != null) {
            AdminOrderDetailVO.RiskVO riskVO = new AdminOrderDetailVO.RiskVO();
            riskVO.setRiskLevel(risk.getRiskLevel());
            riskVO.setManualNote(risk.getManualNote());
            riskVO.setHandledBy(risk.getHandledBy());
            riskVO.setHandledAt(risk.getHandledAt());
            riskVO.setUpdatedAt(risk.getUpdatedAt());
            vo.setRisk(riskVO);
        }

        vo.setAftersales(mapper.selectAftersales(orderId).stream().map(r -> {
            AdminOrderDetailVO.AftersaleVO item = new AdminOrderDetailVO.AftersaleVO();
            item.setAftersaleNo(r.getAftersaleNo());
            item.setType(r.getType());
            item.setStatus(r.getStatus());
            item.setRequestedAmount(r.getRequestedAmount());
            item.setApprovedAmount(r.getApprovedAmount());
            item.setCreatedAt(r.getCreatedAt());
            item.setResolvedAt(r.getResolvedAt());
            return item;
        }).toList());

        vo.setPayments(mapper.selectPayments(orderId).stream().map(r -> {
            AdminOrderDetailVO.PaymentVO item = new AdminOrderDetailVO.PaymentVO();
            item.setId(r.getId());
            item.setProvider(r.getProvider());
            item.setProviderTransactionNo(r.getProviderTransactionNo());
            item.setAmount(r.getAmount());
            item.setStatus(r.getStatus());
            item.setPaidAt(r.getPaidAt());
            item.setCreatedAt(r.getCreatedAt());
            return item;
        }).toList());

        vo.setRefunds(mapper.selectRefunds(orderId).stream().map(r -> {
            AdminOrderDetailVO.RefundVO item = new AdminOrderDetailVO.RefundVO();
            item.setId(r.getId());
            item.setAmount(r.getAmount());
            item.setStatus(r.getStatus());
            item.setReason(r.getReason());
            item.setRefundedAt(r.getRefundedAt());
            item.setCreatedAt(r.getCreatedAt());
            return item;
        }).toList());

        return vo;
    }

    /**
     * 订单概览。
     *
     * <p>7 个状态全量返回（缺省 0），前端不用自己补齐；"今天"按自然日 00:00 起算。
     */
    public AdminOrderStatsVO stats() {
        LocalDateTime todayStart = LocalDate.now().atStartOfDay();

        AdminOrderStatsVO vo = new AdminOrderStatsVO();
        for (String status : OrderStatuses.ALL) {
            vo.getByStatus().put(status, 0L);
        }

        long total = 0;
        for (AdminOrderMapper.StatusCount count : mapper.countByStatus()) {
            long value = count.getTotal() == null ? 0 : count.getTotal();
            vo.getByStatus().put(count.getStatus(), value);
            total += value;
        }
        vo.setTotal(total);

        vo.setTodayCreated(mapper.countCreatedSince(todayStart));
        BigDecimal paid = mapper.sumPaidSince(todayStart);
        vo.setTodayPaidAmount(paid == null ? BigDecimal.ZERO : paid);
        vo.setOverdueUnpaid(mapper.countOverdueUnpaid(LocalDateTime.now()));
        vo.setOpenAftersale(mapper.countOpenAftersales());
        vo.setOpenFlags(mapper.countOpenFlags());
        return vo;
    }

    /* ============================================================
     * 写（仅风控标记与备注，均与订单状态机无关）
     * ============================================================ */

    @Transactional
    public AdminOrderDetailVO.FlagVO addFlag(String orderNo, Map<String, Object> body) {
        requireOnly(body, FLAG_FIELDS);
        String flagCode = requireFlagCode(body.get("flag_code"));

        AdminOrderMapper.OrderRow order = requireOrder(orderNo);
        mapper.upsertFlag(order.getId(), flagCode);

        AdminOrderDetailVO.FlagVO vo = null;
        for (AdminOrderMapper.FlagRow flag : mapper.selectFlags(order.getId())) {
            if (flag.getFlagCode().equals(flagCode)) {
                vo = toFlagVO(flag);
                break;
            }
        }
        if (vo == null) {
            // 刚写入却查不到属于数据异常（例如唯一键冲突后行被并发删除），不能假装成功
            throw BizException.notFound("订单风控标签");
        }

        auditLogger.logRequired(ACTION_FLAG_ADD, TARGET_TYPE, order.getOrderNo(),
                null, Map.of("flagCode", flagCode));
        log.info("后台打标 order={} flag={} actor={}", orderNo, flagCode, identity.id());
        return vo;
    }

    @Transactional
    public AdminOrderDetailVO.FlagVO clearFlag(String orderNo, long flagId) {
        AdminOrderMapper.OrderRow order = requireOrder(orderNo);
        AdminOrderMapper.FlagRow before = mapper.selectFlag(order.getId(), flagId);
        if (before == null) {
            throw BizException.notFound("订单风控标签");
        }
        if (before.getClearedAt() != null) {
            // 幂等语义在这里不适用：重复解除说明前端状态过期，直接报冲突让页面刷新
            throw new BizException(com.zhichi.zhichibackend.common.exception.ErrorCode.CONFLICT,
                    "该标签已解除，请刷新后重试");
        }
        int updated = mapper.clearFlag(order.getId(), flagId);
        if (updated == 0) {
            throw new BizException(com.zhichi.zhichibackend.common.exception.ErrorCode.CONFLICT,
                    "标签状态已变化，请刷新后重试");
        }

        auditLogger.logRequired(ACTION_FLAG_CLEAR, TARGET_TYPE, order.getOrderNo(),
                Map.of("flagCode", before.getFlagCode()), null);
        log.info("后台解标 order={} flagId={} actor={}", orderNo, flagId, identity.id());
        return toFlagVO(mapper.selectFlag(order.getId(), flagId));
    }

    /**
     * 风险等级与人工备注（一单一条）。
     *
     * <p>为什么不接受 {@code handled_by}：处理人只能来自当前登录态，请求体里出现该字段直接 400，
     * 否则等于允许"替别人签处理记录"。
     */
    @Transactional
    public AdminOrderDetailVO.RiskVO updateRisk(String orderNo, Map<String, Object> body) {
        requireOnly(body, RISK_FIELDS);
        String level = requireRiskLevel(body.get("risk_level"));
        String note = requireNote(body.get("note"));

        AdminOrderMapper.OrderRow order = requireOrder(orderNo);
        AdminOrderMapper.RiskRow before = mapper.selectRisk(order.getId());
        mapper.upsertRisk(order.getId(), level, note, identity.id());

        auditLogger.logRequired(ACTION_RISK_NOTE, TARGET_TYPE, order.getOrderNo(),
                before == null ? null : Map.of("riskLevel", before.getRiskLevel(),
                        "note", before.getManualNote() == null ? "" : before.getManualNote()),
                Map.of("riskLevel", level, "note", note));

        AdminOrderMapper.RiskRow after = mapper.selectRisk(order.getId());
        AdminOrderDetailVO.RiskVO vo = new AdminOrderDetailVO.RiskVO();
        vo.setRiskLevel(after.getRiskLevel());
        vo.setManualNote(after.getManualNote());
        vo.setHandledBy(after.getHandledBy());
        vo.setHandledAt(after.getHandledAt());
        vo.setUpdatedAt(after.getUpdatedAt());
        log.info("后台风控备注 order={} level={} actor={}", orderNo, level, identity.id());
        return vo;
    }

    /* ============================================================
     * 内部
     * ============================================================ */

    private AdminOrderMapper.OrderRow requireOrder(String orderNo) {
        if (orderNo == null || orderNo.isBlank()) {
            throw BizException.invalidParam("订单号不能为空");
        }
        AdminOrderMapper.OrderRow row = mapper.selectOrderByNo(orderNo.trim());
        if (row == null) {
            throw BizException.notFound("订单");
        }
        return row;
    }

    private static AdminOrderListItemVO toListItem(AdminOrderMapper.OrderRow row, LocalDateTime now) {
        AdminOrderListItemVO vo = new AdminOrderListItemVO();
        vo.setOrderNo(row.getOrderNo());
        vo.setStatus(row.getStatus());
        vo.setStatusText(STATUS_TEXT.getOrDefault(row.getStatus(), row.getStatus()));
        vo.setBuyerUserId(row.getBuyerUserId());
        vo.setBuyerUserNo(row.getBuyerUserNo());
        vo.setBuyerNickname(row.getBuyerNickname());
        vo.setShopNames(row.getShopNames() == null ? "" : row.getShopNames());
        vo.setItemCount(row.getItemCount());
        vo.setGoodsAmount(row.getGoodsAmount());
        vo.setCouponDiscountAmount(row.getCouponDiscountAmount());
        vo.setShippingFee(row.getShippingFee());
        vo.setPayableAmount(row.getPayableAmount());
        vo.setPaidAmount(row.getPaidAmount());
        vo.setRefundedAmount(row.getRefundedAmount());
        vo.setPayExpireAt(row.getPayExpireAt());
        vo.setCreatedAt(row.getCreatedAt());
        vo.setPaidAt(row.getPaidAt());
        vo.setCompletedAt(row.getCompletedAt());
        vo.setCancelledAt(row.getCancelledAt());
        vo.setOpenFlagCount(row.getOpenFlagCount() == null ? 0 : row.getOpenFlagCount());
        vo.setOpenAftersaleCount(
                row.getOpenAftersaleCount() == null ? 0 : row.getOpenAftersaleCount());
        vo.setOverdue(isOverdue(row, now));
        return vo;
    }

    private static AdminOrderDetailVO.FlagVO toFlagVO(AdminOrderMapper.FlagRow row) {
        AdminOrderDetailVO.FlagVO vo = new AdminOrderDetailVO.FlagVO();
        vo.setId(row.getId());
        vo.setFlagCode(row.getFlagCode());
        vo.setSource(row.getSource());
        vo.setCreatedAt(row.getCreatedAt());
        vo.setClearedAt(row.getClearedAt());
        return vo;
    }

    /** 与 {@code OrderService} 的惰性关单同一判定：unpaid 且 pay_expire_at 已过。 */
    private static boolean isOverdue(AdminOrderMapper.OrderRow row, LocalDateTime now) {
        return "unpaid".equals(row.getStatus())
                && row.getPayExpireAt() != null
                && row.getPayExpireAt().isBefore(now);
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

    private static String requireFlagCode(Object value) {
        if (!(value instanceof String raw) || raw.isBlank()) {
            throw BizException.invalidParam("flag_code 必须是字符串");
        }
        String code = raw.trim();
        if (!FLAG_CODES.contains(code)) {
            throw BizException.invalidParam("不支持的标签编码：" + code);
        }
        return code;
    }

    private static String requireRiskLevel(Object value) {
        if (!(value instanceof String raw) || raw.isBlank()) {
            throw BizException.invalidParam("risk_level 必须是 low / medium / high");
        }
        String level = raw.trim();
        if (!RISK_LEVELS.contains(level)) {
            throw BizException.invalidParam("risk_level 必须是 low / medium / high");
        }
        return level;
    }

    private static String requireNote(Object value) {
        if (value == null) {
            return "";
        }
        if (!(value instanceof String raw)) {
            throw BizException.invalidParam("note 必须是字符串");
        }
        String note = raw.trim();
        if (note.length() > MAX_NOTE) {
            throw BizException.invalidParam("note 不能超过 " + MAX_NOTE + " 个字符");
        }
        return note;
    }
}
