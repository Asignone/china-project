package com.zhichi.zhichibackend.module.shopapplication.controller;

import com.zhichi.zhichibackend.common.api.ApiResponse;
import com.zhichi.zhichibackend.module.shopapplication.dto.ShopApplicationSubmitRequest;
import com.zhichi.zhichibackend.module.shopapplication.service.ShopApplicationService;
import com.zhichi.zhichibackend.module.shopapplication.vo.ShopApplicationVO;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/**
 * 入驻申请（Batch 1 / T0-3，T0-4 扩展撤回）。
 *
 * <p>路径对齐 {@code repositories/account.repository.js}：
 * <pre>
 * GET  /api/v1/shops/applications/mine      我的申请（只按当前身份）
 * POST /api/v1/shops/applications           提交申请
 * POST /api/v1/shops/applications/{no}/withdraw  撤回申请（T0-4，仅本人、仅 pending）
 * </pre>
 *
 * <p><b>身份边界</b>：
 * <ul>
 *   <li>三条路由都在 {@code SecurityPaths.authenticatedMatchers()} 中，仅要求登录态；</li>
 *   <li>身份只来自 {@code CurrentUser}（SecurityContext），<b>不读</b>请求参数里的 userId —— C-08 的前提；</li>
 *   <li>申请状态由后台审批驱动，本类不暴露任何状态字段写入。</li>
 * </ul>
 */
@RestController
@RequestMapping("/api/v1/shops/applications")
public class ShopApplicationController {

    private final ShopApplicationService shopApplicationService;

    public ShopApplicationController(ShopApplicationService shopApplicationService) {
        this.shopApplicationService = shopApplicationService;
    }

    /** 我的申请：忽略任何 userId 查询参数（传了也不生效）。 */
    @GetMapping("/mine")
    public ApiResponse<List<ShopApplicationVO>> mine() {
        return ApiResponse.ok(shopApplicationService.mine());
    }

    /**
     * 提交申请。
     *
     * <p>{@code required = false}：空请求体按"必填缺失"报 400/40001，
     * 让前端拿到可读 message，而不是走 Spring 的通用缺参文案。
     */
    @PostMapping
    public ApiResponse<ShopApplicationVO> submit(@RequestBody(required = false) Map<String, Object> body) {
        return ApiResponse.ok(shopApplicationService.submit(ShopApplicationSubmitRequest.from(body)));
    }

    /** 撤回申请（T0-4）：仅本人、仅 pending；归属在 Service 层再校验一次。 */
    @PostMapping("/{no}/withdraw")
    public ApiResponse<ShopApplicationVO> withdraw(@PathVariable("no") String no) {
        return ApiResponse.ok(shopApplicationService.withdraw(no));
    }
}
