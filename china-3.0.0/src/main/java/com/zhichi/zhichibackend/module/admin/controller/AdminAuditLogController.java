package com.zhichi.zhichibackend.module.admin.controller;

import com.zhichi.zhichibackend.common.api.ApiResponse;
import com.zhichi.zhichibackend.common.api.PageResult;
import com.zhichi.zhichibackend.module.admin.dto.AuditLogQuery;
import com.zhichi.zhichibackend.module.admin.service.AuditLogQueryService;
import com.zhichi.zhichibackend.module.admin.vo.AdminAuditLogVO;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 平台后台 · 审计查询台（P3 · 审计查询台）。
 *
 * <pre>
 * GET /api/v1/admin/audit-logs?action=&target_type=&target_id=&actor_user_id=&from=&to=&page=&page_size=
 * </pre>
 *
 * <p><b>只有这一条读路由</b>：不提供改、删、清空、导出到任意路径的接口。审计是证据，
 * 可查不可改（§5.6）。落在 {@code /admin/**} 下，角色门 + step-up 由既有基础设施保证。
 */
@RestController
@RequestMapping("/api/v1/admin/audit-logs")
public class AdminAuditLogController {

    private final AuditLogQueryService service;

    public AdminAuditLogController(AuditLogQueryService service) {
        this.service = service;
    }

    /**
     * @param action      动作码，精确匹配（application.decide / product.audit / user.disable …）
     * @param targetType  对象类型，精确匹配
     * @param targetId    对象标识，精确匹配
     * @param actorUserId 操作人账号主键
     * @param from        起始时间（含），支持 yyyy-MM-dd / yyyy-MM-dd HH:mm:ss
     * @param to          结束时间（含），只给日期时含当天全天
     */
    @GetMapping
    public ApiResponse<PageResult<AdminAuditLogVO>> list(
            @RequestParam(required = false) String action,
            @RequestParam(name = "target_type", required = false) String targetType,
            @RequestParam(name = "target_id", required = false) String targetId,
            @RequestParam(name = "actor_user_id", required = false) Long actorUserId,
            @RequestParam(required = false) String from,
            @RequestParam(required = false) String to,
            @RequestParam(required = false, defaultValue = "1") int page,
            @RequestParam(name = "page_size", required = false, defaultValue = "20") int pageSize) {

        AuditLogQuery query = new AuditLogQuery();
        query.setAction(action);
        query.setTargetType(targetType);
        query.setTargetId(targetId);
        query.setActorUserId(actorUserId);
        query.setFrom(from);
        query.setTo(to);
        query.setPage(page);
        query.setPageSize(pageSize);
        return ApiResponse.ok(service.list(query));
    }
}
