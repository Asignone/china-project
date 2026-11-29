package com.zhichi.zhichibackend.module.content.controller;

import com.zhichi.zhichibackend.common.api.ApiResponse;
import com.zhichi.zhichibackend.module.content.dto.AnnouncementSaveRequest;
import com.zhichi.zhichibackend.module.content.service.AnnouncementService;
import com.zhichi.zhichibackend.module.content.vo.AnnouncementPageVO;
import com.zhichi.zhichibackend.module.content.vo.AnnouncementVO;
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
 * 平台后台 · 运营内容（平台公告）（P6 · C 线）。
 *
 * <p>路径落在 {@code /api/v1/admin/**}，因此天然获得两道门，无需改 {@code SecurityPaths}：
 * <ol>
 *   <li>{@code SecurityConfig} 的 {@code hasRole("ADMIN")} → 顾客/匠人 403/40301；</li>
 *   <li>{@code AdminStepUpInterceptor} → 管理员未验证 403/40302。</li>
 * </ol>
 *
 * <p>接口清单：
 * <pre>
 *   GET    /admin/announcements                 列表（status/type/audienceScope/keyword/page/pageSize）
 *   GET    /admin/announcements/{id}            详情
 *   POST   /admin/announcements                 新建（定时时间在未来 → scheduled，否则 published）
 *   PATCH  /admin/announcements/{id}            编辑（published 需先下架）
 *   DELETE /admin/announcements/{id}            删除（仅 draft / withdrawn）
 *   POST   /admin/announcements/{id}/publish    发布（draft | scheduled）
 *   POST   /admin/announcements/{id}/withdraw   下架（published | scheduled）
 *   POST   /admin/announcements/{id}/restore    转草稿（withdrawn）
 * </pre>
 */
@RestController
@RequestMapping("/api/v1/admin/announcements")
public class AdminAnnouncementController {

    private final AnnouncementService service;

    public AdminAnnouncementController(AnnouncementService service) {
        this.service = service;
    }

    @GetMapping
    public ApiResponse<AnnouncementPageVO> list(
            @RequestParam(value = "status", required = false) String status,
            @RequestParam(value = "type", required = false) String type,
            @RequestParam(value = "audienceScope", required = false) String audienceScope,
            @RequestParam(value = "keyword", required = false) String keyword,
            @RequestParam(value = "page", defaultValue = "1") int page,
            @RequestParam(value = "pageSize", defaultValue = "20") int pageSize) {
        return ApiResponse.ok(service.list(status, type, audienceScope, keyword, page, pageSize));
    }

    @GetMapping("/{id}")
    public ApiResponse<AnnouncementVO> detail(@PathVariable("id") long id) {
        return ApiResponse.ok(service.detail(id));
    }

    @PostMapping
    public ApiResponse<AnnouncementVO> create(@RequestBody(required = false) AnnouncementSaveRequest req) {
        return ApiResponse.ok(service.create(req));
    }

    @PatchMapping("/{id}")
    public ApiResponse<AnnouncementVO> update(@PathVariable("id") long id,
                                              @RequestBody(required = false) AnnouncementSaveRequest req) {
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

    @PostMapping("/{id}/publish")
    public ApiResponse<AnnouncementVO> publish(@PathVariable("id") long id) {
        return ApiResponse.ok(service.publish(id));
    }

    @PostMapping("/{id}/withdraw")
    public ApiResponse<AnnouncementVO> withdraw(@PathVariable("id") long id) {
        return ApiResponse.ok(service.withdraw(id));
    }

    @PostMapping("/{id}/restore")
    public ApiResponse<AnnouncementVO> restore(@PathVariable("id") long id) {
        return ApiResponse.ok(service.restore(id));
    }
}
