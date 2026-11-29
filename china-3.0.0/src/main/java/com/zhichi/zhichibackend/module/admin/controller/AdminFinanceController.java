package com.zhichi.zhichibackend.module.admin.controller;

import com.zhichi.zhichibackend.common.api.ApiResponse;
import com.zhichi.zhichibackend.common.api.PageResult;
import com.zhichi.zhichibackend.module.admin.dto.AdminLedgerQuery;
import com.zhichi.zhichibackend.module.admin.dto.AdminSettlementQuery;
import com.zhichi.zhichibackend.module.admin.mapper.AdminFinanceMapper;
import com.zhichi.zhichibackend.module.admin.service.AdminFinanceService;
import com.zhichi.zhichibackend.module.admin.vo.AdminFinanceOverviewVO;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * 平台后台 · 财务与结算（只读）。
 *
 * <pre>
 * GET /api/v1/admin/finance/overview                交易 / 结算 / 流水三段概览
 * GET /api/v1/admin/finance/settlements             结算单列表（shop_id / status / period_from / period_to）
 * GET /api/v1/admin/finance/settlements/{no}        结算单详情（单头 + 明细）
 * GET /api/v1/admin/finance/ledger                  平台资金流水（account_type / direction / source_type / from / to）
 * </pre>
 *
 * <p><b>没有任何写路由</b>：打款、标记已结算、生成结算单都会真实改变资金结论，
 * 按任务约束与 D-07/D-08 未授权。响应里 {@code payoutsAvailable=false} +
 * {@code payoutsBlockedReason} 让前端据此隐藏按钮。
 */
@RestController
@RequestMapping("/api/v1/admin/finance")
public class AdminFinanceController {

    private final AdminFinanceService service;

    public AdminFinanceController(AdminFinanceService service) {
        this.service = service;
    }

    @GetMapping("/overview")
    public ApiResponse<AdminFinanceOverviewVO> overview() {
        return ApiResponse.ok(service.overview());
    }

    @GetMapping("/settlements")
    public ApiResponse<PageResult<AdminFinanceMapper.SettlementRow>> settlements(
            @RequestParam(name = "shop_id", required = false) Long shopId,
            @RequestParam(required = false) String status,
            @RequestParam(name = "period_from", required = false) String periodFrom,
            @RequestParam(name = "period_to", required = false) String periodTo,
            @RequestParam(required = false, defaultValue = "1") int page,
            @RequestParam(name = "page_size", required = false, defaultValue = "20") int pageSize) {

        AdminSettlementQuery query = new AdminSettlementQuery();
        query.setShopId(shopId);
        query.setStatus(status);
        query.setPeriodFrom(periodFrom);
        query.setPeriodTo(periodTo);
        query.setPage(page);
        query.setPageSize(pageSize);
        return ApiResponse.ok(service.settlements(query));
    }

    @GetMapping("/settlements/{no}")
    public ApiResponse<Map<String, Object>> settlementDetail(@PathVariable String no) {
        return ApiResponse.ok(service.settlementDetail(no));
    }

    @GetMapping("/ledger")
    public ApiResponse<PageResult<AdminFinanceMapper.LedgerRow>> ledger(
            @RequestParam(name = "account_type", required = false) String accountType,
            @RequestParam(required = false) String direction,
            @RequestParam(name = "source_type", required = false) String sourceType,
            @RequestParam(required = false) String from,
            @RequestParam(required = false) String to,
            @RequestParam(required = false, defaultValue = "1") int page,
            @RequestParam(name = "page_size", required = false, defaultValue = "20") int pageSize) {

        AdminLedgerQuery query = new AdminLedgerQuery();
        query.setAccountType(accountType);
        query.setDirection(direction);
        query.setSourceType(sourceType);
        query.setFrom(from);
        query.setTo(to);
        query.setPage(page);
        query.setPageSize(pageSize);
        return ApiResponse.ok(service.ledger(query));
    }
}
