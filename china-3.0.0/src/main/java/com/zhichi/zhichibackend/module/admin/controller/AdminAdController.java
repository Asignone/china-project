package com.zhichi.zhichibackend.module.admin.controller;

import com.zhichi.zhichibackend.common.api.ApiResponse;
import com.zhichi.zhichibackend.common.api.PageResult;
import com.zhichi.zhichibackend.module.admin.dto.AdminAdQuery;
import com.zhichi.zhichibackend.module.admin.mapper.AdminAdMapper;
import com.zhichi.zhichibackend.module.admin.service.AdminAdService;
import com.zhichi.zhichibackend.module.admin.vo.AdminAdVO;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/**
 * 平台后台 · 轮播图与广告投放。
 *
 * <pre>
 * GET  /api/v1/admin/ads/positions            广告位字典（含启用状态与计划数）
 * GET  /api/v1/admin/ads/campaigns            投放计划列表（position_code / status / keyword / shop_id）
 * POST /api/v1/admin/ads/campaigns            新建（恒为 draft）
 * GET  /api/v1/admin/ads/campaigns/{no}       详情
 * PATCH /api/v1/admin/ads/campaigns/{no}      字段级更新
 * POST /api/v1/admin/ads/campaigns/{no}/status  {status: online|paused|offline, note}
 * </pre>
 *
 * <p>路径刻意放在 {@code /admin/ads} 而不是复用 {@code /ads}：
 * C 端 {@code /ads/home/hero}、{@code /ads/events} 是公开/半公开入口，混在一起容易误开放写能力。
 */
@RestController
@RequestMapping("/api/v1/admin/ads")
public class AdminAdController {

    private final AdminAdService service;

    public AdminAdController(AdminAdService service) {
        this.service = service;
    }

    @GetMapping("/positions")
    public ApiResponse<List<AdminAdMapper.PositionRow>> positions() {
        return ApiResponse.ok(service.positions());
    }

    @GetMapping("/campaigns")
    public ApiResponse<PageResult<AdminAdVO>> list(
            @RequestParam(name = "position_code", required = false) String positionCode,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String keyword,
            @RequestParam(name = "shop_id", required = false) Long shopId,
            @RequestParam(required = false, defaultValue = "1") int page,
            @RequestParam(name = "page_size", required = false, defaultValue = "20") int pageSize) {

        AdminAdQuery query = new AdminAdQuery();
        query.setPositionCode(positionCode);
        query.setStatus(status);
        query.setKeyword(keyword);
        query.setShopId(shopId);
        query.setPage(page);
        query.setPageSize(pageSize);
        return ApiResponse.ok(service.list(query));
    }

    @PostMapping("/campaigns")
    public ApiResponse<AdminAdVO> create(@RequestBody(required = false) Map<String, Object> body) {
        return ApiResponse.ok(service.create(body));
    }

    @GetMapping("/campaigns/{no}")
    public ApiResponse<AdminAdVO> detail(@PathVariable String no) {
        return ApiResponse.ok(service.detail(no));
    }

    @org.springframework.web.bind.annotation.PatchMapping("/campaigns/{no}")
    public ApiResponse<AdminAdVO> update(@PathVariable String no,
                                         @RequestBody(required = false) Map<String, Object> body) {
        return ApiResponse.ok(service.update(no, body));
    }

    @PostMapping("/campaigns/{no}/status")
    public ApiResponse<AdminAdVO> setStatus(@PathVariable String no,
                                            @RequestBody(required = false) Map<String, Object> body) {
        return ApiResponse.ok(service.setStatus(no, body));
    }
}
