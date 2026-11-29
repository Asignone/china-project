package com.zhichi.zhichibackend.module.admin.controller;

import com.zhichi.zhichibackend.common.api.ApiResponse;
import com.zhichi.zhichibackend.module.admin.service.AdminDashboardService;
import com.zhichi.zhichibackend.module.admin.vo.AdminDashboardVO;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 平台后台 · 工作台。
 *
 * <pre>
 * GET /api/v1/admin/dashboard   首屏四组计数（账号 / 商家 / 待办 / 交易）
 * </pre>
 *
 * <p>权限：{@code /admin/**} → {@code ROLE_ADMIN} + step-up，既有基础设施保证。
 */
@RestController
@RequestMapping("/api/v1/admin/dashboard")
public class AdminDashboardController {

    private final AdminDashboardService service;

    public AdminDashboardController(AdminDashboardService service) {
        this.service = service;
    }

    @GetMapping
    public ApiResponse<AdminDashboardVO> stats() {
        return ApiResponse.ok(service.stats());
    }
}
