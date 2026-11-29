package com.zhichi.zhichibackend.module.admin.controller;

import com.zhichi.zhichibackend.common.api.ApiResponse;
import com.zhichi.zhichibackend.common.api.PageResult;
import com.zhichi.zhichibackend.module.admin.dto.AdminOrderQuery;
import com.zhichi.zhichibackend.module.admin.service.AdminOrderService;
import com.zhichi.zhichibackend.module.admin.vo.AdminOrderDetailVO;
import com.zhichi.zhichibackend.module.admin.vo.AdminOrderListItemVO;
import com.zhichi.zhichibackend.module.admin.vo.AdminOrderStatsVO;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * 平台后台 · 订单管理（P3 阶段四）。
 *
 * <pre>
 * GET  /api/v1/admin/orders                 订单列表（status / keyword / shop_id / from / to / risk_only）
 * GET  /api/v1/admin/orders/stats           订单概览（7 状态计数 + 今日 + 超时未付 + 风控/售后在跑数）
 * GET  /api/v1/admin/orders/{no}            订单详情（明细/子单/流水/风控/售后/支付）
 * POST /api/v1/admin/orders/{no}/flags      {flag_code} 人工打标
 * POST /api/v1/admin/orders/{no}/flags/{id}/clear   解除标签
 * POST /api/v1/admin/orders/{no}/risk       {risk_level, note} 风险等级与人工备注
 * </pre>
 *
 * <p><b>为什么没有"改订单状态""改金额""退款"三条路由</b>：
 * 订单状态机由 {@code OrderService} 的三条边 + 支付流程驱动，后台改状态会绕过库存回补、
 * 券回退与超时判定；金额与退款按 D-07（支付未接入）/D-08（双人复核未设计）硬阻塞。
 * 后台在这里只承担"看得清 + 标得准"，不承担"替用户付/退钱"。
 *
 * <p>权限：前缀 {@code /admin/**} → {@code ROLE_ADMIN} + step-up，由既有基础设施保证。
 */
@RestController
@RequestMapping("/api/v1/admin/orders")
public class AdminOrderController {

    private final AdminOrderService service;

    public AdminOrderController(AdminOrderService service) {
        this.service = service;
    }

    /**
     * 订单列表。
     *
     * @param status   7 个库值之一；空 = 全部
     * @param keyword  订单号 / 买家编号 / 买家昵称 模糊匹配
     * @param shopId   只看涉及某店铺的订单
     * @param from     创建日期下界 yyyy-MM-dd（含）
     * @param to       创建日期上界 yyyy-MM-dd（含当天）
     * @param riskOnly true = 只看有未解除风控标签的订单
     */
    @GetMapping
    public ApiResponse<PageResult<AdminOrderListItemVO>> list(
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String keyword,
            @RequestParam(name = "shop_id", required = false) Long shopId,
            @RequestParam(required = false) String from,
            @RequestParam(required = false) String to,
            @RequestParam(name = "risk_only", required = false, defaultValue = "false") boolean riskOnly,
            @RequestParam(required = false, defaultValue = "1") int page,
            @RequestParam(name = "page_size", required = false, defaultValue = "20") int pageSize) {

        AdminOrderQuery query = new AdminOrderQuery();
        query.setStatus(status);
        query.setKeyword(keyword);
        query.setShopId(shopId);
        query.setFrom(from);
        query.setTo(to);
        query.setRiskOnly(riskOnly);
        query.setPage(page);
        query.setPageSize(pageSize);
        return ApiResponse.ok(service.list(query));
    }

    @GetMapping("/stats")
    public ApiResponse<AdminOrderStatsVO> stats() {
        return ApiResponse.ok(service.stats());
    }

    @GetMapping("/{no}")
    public ApiResponse<AdminOrderDetailVO> detail(@PathVariable String no) {
        return ApiResponse.ok(service.detail(no));
    }

    @PostMapping("/{no}/flags")
    public ApiResponse<AdminOrderDetailVO.FlagVO> addFlag(@PathVariable String no,
                                                          @RequestBody(required = false) Map<String, Object> body) {
        return ApiResponse.ok(service.addFlag(no, body));
    }

    @PostMapping("/{no}/flags/{flagId}/clear")
    public ApiResponse<AdminOrderDetailVO.FlagVO> clearFlag(@PathVariable String no,
                                                            @PathVariable long flagId) {
        return ApiResponse.ok(service.clearFlag(no, flagId));
    }

    @PostMapping("/{no}/risk")
    public ApiResponse<AdminOrderDetailVO.RiskVO> updateRisk(@PathVariable String no,
                                                             @RequestBody(required = false) Map<String, Object> body) {
        return ApiResponse.ok(service.updateRisk(no, body));
    }
}
