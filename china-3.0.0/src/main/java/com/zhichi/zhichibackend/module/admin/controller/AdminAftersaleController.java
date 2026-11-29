package com.zhichi.zhichibackend.module.admin.controller;

import com.zhichi.zhichibackend.common.api.ApiResponse;
import com.zhichi.zhichibackend.common.api.PageResult;
import com.zhichi.zhichibackend.module.admin.dto.AdminAftersaleQuery;
import com.zhichi.zhichibackend.module.admin.service.AdminAftersaleService;
import com.zhichi.zhichibackend.module.admin.vo.AdminAftersaleVO;
import com.zhichi.zhichibackend.module.aftersale.vo.AftersaleVO;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * 平台后台 · 售后管理。
 *
 * <pre>
 * GET  /api/v1/admin/aftersales              售后单列表（status / type / keyword / shop_id / from / to）
 * GET  /api/v1/admin/aftersales/stats        状态计数（7 状态全量）
 * GET  /api/v1/admin/aftersales/{no}         售后详情（明细 / 凭证 / 流水）
 * POST /api/v1/admin/aftersales/{no}/status  {to: agreed|rejected, note, approved_amount}
 * </pre>
 *
 * <p><b>没有 {@code refunding} / {@code done} 入口</b>：退款执行未授权（D-07 支付未接入、
 * D-08 双人复核未设计），{@code AftersaleService} 与 SQL 白名单双重拒绝。
 * 前端页面把这两个动作显式标为"待退款能力"，不提供点了会失败的按钮。
 */
@RestController
@RequestMapping("/api/v1/admin/aftersales")
public class AdminAftersaleController {

    private final AdminAftersaleService service;

    public AdminAftersaleController(AdminAftersaleService service) {
        this.service = service;
    }

    @GetMapping
    public ApiResponse<PageResult<AdminAftersaleVO>> list(
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String type,
            @RequestParam(required = false) String keyword,
            @RequestParam(name = "shop_id", required = false) Long shopId,
            @RequestParam(required = false) String from,
            @RequestParam(required = false) String to,
            @RequestParam(required = false, defaultValue = "1") int page,
            @RequestParam(name = "page_size", required = false, defaultValue = "20") int pageSize) {

        AdminAftersaleQuery query = new AdminAftersaleQuery();
        query.setStatus(status);
        query.setType(type);
        query.setKeyword(keyword);
        query.setShopId(shopId);
        query.setFrom(from);
        query.setTo(to);
        query.setPage(page);
        query.setPageSize(pageSize);
        return ApiResponse.ok(service.list(query));
    }

    @GetMapping("/stats")
    public ApiResponse<Map<String, Long>> stats() {
        return ApiResponse.ok(service.statusCounts());
    }

    @GetMapping("/{no}")
    public ApiResponse<AftersaleVO> detail(@PathVariable String no) {
        return ApiResponse.ok(service.detail(no));
    }

    @PostMapping("/{no}/status")
    public ApiResponse<AftersaleVO> decide(@PathVariable String no,
                                           @RequestBody(required = false) Map<String, Object> body) {
        return ApiResponse.ok(service.decide(no, body));
    }
}
