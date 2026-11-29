package com.zhichi.zhichibackend.module.admin.controller;

import com.zhichi.zhichibackend.common.api.ApiResponse;
import com.zhichi.zhichibackend.common.api.PageResult;
import com.zhichi.zhichibackend.module.admin.dto.AdminDisputeQuery;
import com.zhichi.zhichibackend.module.admin.service.AdminDisputeService;
import com.zhichi.zhichibackend.module.admin.vo.AdminDisputeVO;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * 平台后台 · 争议仲裁。
 *
 * <pre>
 * GET  /api/v1/admin/disputes          争议单列表（status / keyword / from / to）
 * GET  /api/v1/admin/disputes/stats    状态计数
 * GET  /api/v1/admin/disputes/{no}     详情（主张 / 答辩 / 备注 / 时间线 / 证据）
 * POST /api/v1/admin/disputes/{no}/notes  {content, tag} 追加仲裁备注
 * </pre>
 *
 * <p><b>没有裁决路由</b>：裁决必须同时产生退款，退款执行仍被 D-07/D-08 阻塞。
 * 详情里 {@code verdictAvailable=false} + {@code verdictBlockedReason} 明确说明原因，
 * 前端据此禁用裁决按钮，而不是给一个点了会 501 的入口。
 */
@RestController
@RequestMapping("/api/v1/admin/disputes")
public class AdminDisputeController {

    private final AdminDisputeService service;

    public AdminDisputeController(AdminDisputeService service) {
        this.service = service;
    }

    @GetMapping
    public ApiResponse<PageResult<AdminDisputeVO>> list(
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) String from,
            @RequestParam(required = false) String to,
            @RequestParam(required = false, defaultValue = "1") int page,
            @RequestParam(name = "page_size", required = false, defaultValue = "20") int pageSize) {

        AdminDisputeQuery query = new AdminDisputeQuery();
        query.setStatus(status);
        query.setKeyword(keyword);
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
    public ApiResponse<AdminDisputeVO> detail(@PathVariable String no) {
        return ApiResponse.ok(service.detail(no));
    }

    @PostMapping("/{no}/notes")
    public ApiResponse<AdminDisputeVO.NoteVO> addNote(@PathVariable String no,
                                                      @RequestBody(required = false) Map<String, Object> body) {
        return ApiResponse.ok(service.addNote(no, body));
    }
}
