package com.zhichi.zhichibackend.module.admin.controller;

import com.zhichi.zhichibackend.common.api.ApiResponse;
import com.zhichi.zhichibackend.common.api.PageResult;
import com.zhichi.zhichibackend.module.admin.dto.AdminBidQuery;
import com.zhichi.zhichibackend.module.admin.mapper.AdminBidMapper;
import com.zhichi.zhichibackend.module.admin.service.AdminBidService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * 平台后台 · 关键词竞价。
 *
 * <pre>
 * GET   /api/v1/admin/bids               关键词列表（status / keyword / shop_id）
 * POST  /api/v1/admin/bids               新增（初始 enabled）
 * GET   /api/v1/admin/bids/{id}          详情
 * PATCH /api/v1/admin/bids/{id}          字段级更新（不含 quality_score）
 * POST  /api/v1/admin/bids/{id}/status   {status: enabled|disabled, note}
 * </pre>
 *
 * <p>没有 DELETE：停用即"删除"，理由见 {@code AdminBidMapper}（CASCADE 会带走历史投放统计）。
 */
@RestController
@RequestMapping("/api/v1/admin/bids")
public class AdminBidController {

    private final AdminBidService service;

    public AdminBidController(AdminBidService service) {
        this.service = service;
    }

    @GetMapping
    public ApiResponse<PageResult<AdminBidMapper.Row>> list(
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String keyword,
            @RequestParam(name = "shop_id", required = false) Long shopId,
            @RequestParam(required = false, defaultValue = "1") int page,
            @RequestParam(name = "page_size", required = false, defaultValue = "20") int pageSize) {

        AdminBidQuery query = new AdminBidQuery();
        query.setStatus(status);
        query.setKeyword(keyword);
        query.setShopId(shopId);
        query.setPage(page);
        query.setPageSize(pageSize);
        return ApiResponse.ok(service.list(query));
    }

    @PostMapping
    public ApiResponse<AdminBidMapper.Row> create(@RequestBody(required = false) Map<String, Object> body) {
        return ApiResponse.ok(service.create(body));
    }

    @GetMapping("/{id}")
    public ApiResponse<AdminBidMapper.Row> detail(@PathVariable long id) {
        return ApiResponse.ok(service.detail(id));
    }

    @PatchMapping("/{id}")
    public ApiResponse<AdminBidMapper.Row> update(@PathVariable long id,
                                                  @RequestBody(required = false) Map<String, Object> body) {
        return ApiResponse.ok(service.update(id, body));
    }

    @PostMapping("/{id}/status")
    public ApiResponse<AdminBidMapper.Row> setStatus(@PathVariable long id,
                                                     @RequestBody(required = false) Map<String, Object> body) {
        return ApiResponse.ok(service.setStatus(id, body));
    }
}
