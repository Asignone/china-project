package com.zhichi.zhichibackend.module.content.controller;

import com.zhichi.zhichibackend.common.api.ApiResponse;
import com.zhichi.zhichibackend.module.content.dto.ActivityApplicationCreateRequest;
import com.zhichi.zhichibackend.module.content.dto.ActivityResultRequest;
import com.zhichi.zhichibackend.module.content.dto.ActivitySaveRequest;
import com.zhichi.zhichibackend.module.content.dto.ActivityStatusRequest;
import com.zhichi.zhichibackend.module.content.dto.ApplicationReviewRequest;
import com.zhichi.zhichibackend.module.content.service.ActivityService;
import com.zhichi.zhichibackend.module.content.vo.ActivityApplicationVO;
import com.zhichi.zhichibackend.module.content.vo.ActivityPageVO;
import com.zhichi.zhichibackend.module.content.vo.ActivityVO;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 平台后台 · 运营内容（运营活动）（P6 · C 线）。
 *
 * <p>与公告同一套门：{@code /api/v1/admin/**} 由 {@code SecurityConfig} 要求 ADMIN，
 * 由 {@code AdminStepUpInterceptor} 要求 step-up，两者都不需要改 {@code SecurityPaths}。
 *
 * <p>接口清单：
 * <pre>
 *   GET    /admin/activities                                 列表（status/keyword/page/pageSize）
 *   GET    /admin/activities/{id}                            详情（含报名清单与效果数据）
 *   POST   /admin/activities                                 新建（恒为 draft）
 *   PATCH  /admin/activities/{id}                            编辑（不改 status）
 *   DELETE /admin/activities/{id}                            删除（仅 draft / ended）
 *   POST   /admin/activities/{id}/status                     状态流转（draft→enrolling→online→ended）
 *   POST   /admin/activities/{id}/applications               平台代报名（仅 enrolling）
 *   POST   /admin/activities/{id}/applications/{appId}/review 单条审核
 *   POST   /admin/activities/{id}/applications/batch-review  批量审核（返回实际处理条数）
 *   POST   /admin/activities/{id}/result                     效果回收（进行中 → 已结束）
 * </pre>
 */
@RestController
@RequestMapping("/api/v1/admin/activities")
public class AdminActivityController {

    private final ActivityService service;

    public AdminActivityController(ActivityService service) {
        this.service = service;
    }

    @GetMapping
    public ApiResponse<ActivityPageVO> list(
            @RequestParam(value = "status", required = false) String status,
            @RequestParam(value = "keyword", required = false) String keyword,
            @RequestParam(value = "page", defaultValue = "1") int page,
            @RequestParam(value = "pageSize", defaultValue = "20") int pageSize) {
        return ApiResponse.ok(service.list(status, keyword, page, pageSize));
    }

    @GetMapping("/{id}")
    public ApiResponse<ActivityVO> detail(@PathVariable("id") long id) {
        return ApiResponse.ok(service.detail(id));
    }

    @PostMapping
    public ApiResponse<ActivityVO> create(@RequestBody(required = false) ActivitySaveRequest req) {
        return ApiResponse.ok(service.create(req));
    }

    @PatchMapping("/{id}")
    public ApiResponse<ActivityVO> update(@PathVariable("id") long id,
                                          @RequestBody(required = false) ActivitySaveRequest req) {
        return ApiResponse.ok(service.update(id, req));
    }

    @DeleteMapping("/{id}")
    public ApiResponse<Map<String, Object>> delete(@PathVariable("id") long id) {
        service.delete(id);
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("id", id);
        data.put("deleted", true);
        return ApiResponse.ok(data);
    }

    @PostMapping("/{id}/status")
    public ApiResponse<ActivityVO> changeStatus(@PathVariable("id") long id,
                                                @RequestBody(required = false) ActivityStatusRequest req) {
        return ApiResponse.ok(service.changeStatus(id, req == null ? null : req.getStatus()));
    }

    @PostMapping("/{id}/applications")
    public ApiResponse<ActivityApplicationVO> createApplication(
            @PathVariable("id") long id,
            @RequestBody(required = false) ActivityApplicationCreateRequest req) {
        return ApiResponse.ok(service.createApplication(id, req));
    }

    @PostMapping("/{id}/applications/{appId}/review")
    public ApiResponse<ActivityApplicationVO> review(
            @PathVariable("id") long id,
            @PathVariable("appId") long appId,
            @RequestBody(required = false) ApplicationReviewRequest req) {
        return ApiResponse.ok(service.reviewApplication(id, appId, req));
    }

    @PostMapping("/{id}/applications/batch-review")
    public ApiResponse<Map<String, Object>> batchReview(
            @PathVariable("id") long id,
            @RequestBody(required = false) ApplicationReviewRequest req) {
        int count = service.batchReview(id, req);
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("activityId", id);
        data.put("count", count);
        return ApiResponse.ok(data);
    }

    @PostMapping("/{id}/result")
    public ApiResponse<ActivityVO> collectResult(@PathVariable("id") long id,
                                                 @RequestBody(required = false) ActivityResultRequest req) {
        return ApiResponse.ok(service.collectResult(id, req));
    }
}
