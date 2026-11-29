package com.zhichi.zhichibackend.module.admin.controller;

import com.zhichi.zhichibackend.common.api.ApiResponse;
import com.zhichi.zhichibackend.common.api.PageResult;
import com.zhichi.zhichibackend.module.admin.dto.AccountQuery;
import com.zhichi.zhichibackend.module.admin.dto.AccountStatusRequest;
import com.zhichi.zhichibackend.module.admin.service.AdminAccountService;
import com.zhichi.zhichibackend.module.admin.vo.AdminAccountDetailVO;
import com.zhichi.zhichibackend.module.admin.vo.AdminAccountVO;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * 平台后台 · 用户管理（P3 · 用户管理）。
 *
 * <p>此前只有 {@code GET /api/v1/admin/accounts} 一条 501 占位；本轮把它做实，并补状态变更。
 * 两条路由都在 {@code /admin/**} 下，角色门 + step-up 由既有基础设施保证，
 * 本控制器不重复判权限、不读任何身份参数。
 *
 * <pre>
 * GET  /api/v1/admin/accounts                     账号列表（role / status / keyword / is_test）
 * POST /api/v1/admin/accounts/{id}/status         {status: active|disabled, note}
 * </pre>
 *
 * <p><b>为什么不在这里做角色授予</b>：角色动作走 {@code POST /auth/artisan/grant|revoke}
 * （{@code ArtisanRoleService}），职责单一，避免"禁用顺手改角色"这种难追溯的复合操作。
 */
@RestController
@RequestMapping("/api/v1/admin")
public class AdminController {

    private final AdminAccountService accountService;

    public AdminController(AdminAccountService accountService) {
        this.accountService = accountService;
    }

    /**
     * 账号列表。
     *
     * @param role    customer / artisan / admin；空 = 不限（{@code role=artisan} 即匠人审核队列）
     * @param status  active / disabled；空 = 不限
     * @param keyword 用户编号 / 昵称 模糊匹配
     * @param isTest  true 只看测试号，false 只看正式号，空 = 不限
     */
    @GetMapping("/accounts")
    public ApiResponse<PageResult<AdminAccountVO>> accounts(
            @RequestParam(required = false) String role,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String keyword,
            @RequestParam(name = "is_test", required = false) Boolean isTest,
            @RequestParam(required = false, defaultValue = "1") int page,
            @RequestParam(name = "page_size", required = false, defaultValue = "20") int pageSize) {

        AccountQuery query = new AccountQuery();
        query.setRole(role);
        query.setStatus(status);
        query.setKeyword(keyword);
        query.setIsTest(isTest);
        query.setPage(page);
        query.setPageSize(pageSize);
        return ApiResponse.ok(accountService.list(query));
    }

    /** 单账号详情：账号状态 + 店铺归属 + 业务计数（订单/售后/评价/地址）。 */
    @GetMapping("/accounts/{id}")
    public ApiResponse<AdminAccountDetailVO> detail(@PathVariable long id) {
        return ApiResponse.ok(accountService.detail(id));
    }

    /** 禁用 / 启用（不能禁用自己或管理员账号；注销不开放）。 */
    @PostMapping("/accounts/{id}/status")
    public ApiResponse<AdminAccountVO> changeStatus(@PathVariable long id,
                                                    @RequestBody(required = false) Map<String, Object> body) {
        return ApiResponse.ok(accountService.changeStatus(id, AccountStatusRequest.from(body)));
    }
}
