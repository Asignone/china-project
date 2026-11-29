package com.zhichi.zhichibackend.module.admin.service;

import com.zhichi.zhichibackend.common.api.PageResult;
import com.zhichi.zhichibackend.common.exception.BizException;
import com.zhichi.zhichibackend.module.admin.dto.AdminLedgerQuery;
import com.zhichi.zhichibackend.module.admin.dto.AdminSettlementQuery;
import com.zhichi.zhichibackend.module.admin.mapper.AdminFinanceMapper;
import com.zhichi.zhichibackend.module.admin.vo.AdminFinanceOverviewVO;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 平台后台 · 财务与结算（<b>只读</b>）。
 *
 * <p><b>为什么整块是只读的</b>：
 * <ul>
 *   <li>结算单生成、打款、标记已结算都会真实改变"该给商家多少钱"的结论，
 *       属于资金动作；按任务约束"不触发真实付款或资金操作"，也按 D-07/D-08 未授权；</li>
 *   <li>本服务只做查询与口径说明，不提供任何 <b>写</b> 方法，
 *       因此不存在"点了没生效"或"点了多退了一笔"的可能；</li>
 *   <li>页面上的打款按钮由 {@code payoutsAvailable=false} 驱动隐藏，原因随响应返回，
 *       不靠前端硬编码一句"暂不支持"。</li>
 * </ul>
 *
 * <p><b>金额口径</b>：全部来自库中已有列（{@code orders.paid_amount}、
 * {@code shop_settlement.payable_amount}、{@code platform_ledger_entry.amount}），
 * 不做佣金率推算、不做汇率换算、不做跨表加总。
 */
@Service
public class AdminFinanceService {

    private static final String PAYOUT_BLOCKED =
            "结算打款与\"标记已结算\"属资金动作，需支付通道接入与双人复核机制，当前不可用；"
                    + "请按线下财务流程处理并在结算单中备注";

    private final AdminFinanceMapper mapper;

    public AdminFinanceService(AdminFinanceMapper mapper) {
        this.mapper = mapper;
    }

    public PageResult<AdminFinanceMapper.SettlementRow> settlements(AdminSettlementQuery query) {
        long total = mapper.countSettlements(query.getShopId(), query.getStatus(),
                query.periodFromDate(), query.periodToDate());
        var rows = mapper.selectSettlements(query.getShopId(), query.getStatus(),
                query.periodFromDate(), query.periodToDate(), query.offset(), query.getPageSize());
        return PageResult.of(rows, total, query.getPage(), query.getPageSize());
    }

    /** 结算单详情：单头 + 明细（明细为空是正常状态——尚未归集子单）。 */
    public Map<String, Object> settlementDetail(String settlementNo) {
        if (settlementNo == null || settlementNo.isBlank()) {
            throw BizException.invalidParam("结算单号不能为空");
        }
        AdminFinanceMapper.SettlementRow row = mapper.selectSettlementByNo(settlementNo.trim());
        if (row == null) {
            throw BizException.notFound("结算单");
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("settlement", row);
        result.put("items", mapper.selectSettlementItems(row.getId()));
        result.put("payoutAvailable", false);
        result.put("payoutBlockedReason", PAYOUT_BLOCKED);
        return result;
    }

    public PageResult<AdminFinanceMapper.LedgerRow> ledger(AdminLedgerQuery query) {
        long total = mapper.countLedger(query.getAccountType(), query.getDirection(),
                query.getSourceType(), query.fromTime(), query.toTimeExclusive());
        var rows = mapper.selectLedger(query.getAccountType(), query.getDirection(),
                query.getSourceType(), query.fromTime(), query.toTimeExclusive(),
                query.offset(), query.getPageSize());
        return PageResult.of(rows, total, query.getPage(), query.getPageSize());
    }

    public AdminFinanceOverviewVO overview() {
        AdminFinanceOverviewVO vo = new AdminFinanceOverviewVO();

        AdminFinanceMapper.TradeSummary trade = mapper.selectTradeSummary();
        if (trade != null) {
            vo.getTrade().setTotalOrderCount(nvl(trade.getTotalOrderCount()));
            vo.getTrade().setPaidOrderCount(nvl(trade.getPaidOrderCount()));
            vo.getTrade().setCompletedOrderCount(nvl(trade.getCompletedOrderCount()));
            vo.getTrade().setPaidAmount(nvl(trade.getPaidAmount()));
            vo.getTrade().setRefundedAmount(nvl(trade.getRefundedAmount()));
        }

        // 三个状态全量返回，缺省 0：前端不用写 `?? {count:0}`
        vo.getSettlements().put("pending", new AdminFinanceOverviewVO.SettlementSummary());
        vo.getSettlements().put("paid", new AdminFinanceOverviewVO.SettlementSummary());
        vo.getSettlements().put("closed", new AdminFinanceOverviewVO.SettlementSummary());
        for (AdminFinanceMapper.SettlementSummaryRow row : mapper.summarizeSettlements()) {
            AdminFinanceOverviewVO.SettlementSummary summary =
                    new AdminFinanceOverviewVO.SettlementSummary();
            summary.setCount(nvl(row.getTotal()));
            summary.setPayableAmount(nvl(row.getPayableAmount()));
            vo.getSettlements().put(row.getStatus(), summary);
        }

        vo.setPendingSettleAmount(nvl(mapper.sumPendingSettle()));

        for (AdminFinanceMapper.LedgerDirectionRow row : mapper.summarizeLedger()) {
            if ("in".equals(row.getDirection())) {
                vo.getLedger().setInCount(nvl(row.getTotal()));
                vo.getLedger().setInAmount(nvl(row.getAmount()));
            } else if ("out".equals(row.getDirection())) {
                vo.getLedger().setOutCount(nvl(row.getTotal()));
                vo.getLedger().setOutAmount(nvl(row.getAmount()));
            }
        }

        vo.setPayoutsAvailable(false);
        vo.setPayoutsBlockedReason(PAYOUT_BLOCKED);
        return vo;
    }

    private static long nvl(Long value) {
        return value == null ? 0L : value;
    }

    private static BigDecimal nvl(BigDecimal value) {
        return value == null ? BigDecimal.ZERO : value;
    }
}
