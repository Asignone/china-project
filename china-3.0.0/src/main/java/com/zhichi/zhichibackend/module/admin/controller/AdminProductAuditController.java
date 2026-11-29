package com.zhichi.zhichibackend.module.admin.controller;

import com.zhichi.zhichibackend.common.api.ApiResponse;
import com.zhichi.zhichibackend.common.api.PageResult;
import com.zhichi.zhichibackend.module.admin.dto.ProductAuditQuery;
import com.zhichi.zhichibackend.module.admin.dto.ProductAuditRequest;
import com.zhichi.zhichibackend.module.admin.service.ProductAuditService;
import com.zhichi.zhichibackend.module.product.vo.ProductManageVO;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * 平台后台 · 商品审核（P3）。
 *
 * <p><b>四条路由全部落在 {@code /api/v1/admin/**}，因此不需要改 {@code SecurityPaths}</b>：
 * <ol>
 *   <li>{@code SecurityConfig} 对该前缀要求 {@code ROLE_ADMIN}（顾客/匠人 → 403/40301）；</li>
 *   <li>{@code AdminStepUpInterceptor} 对该前缀要求 step-up 有效（未验证/过期 → 403/40302）。</li>
 * </ol>
 * 两道门都是既有基础设施，本控制器不重复判权限，也不读任何身份参数。
 *
 * <pre>
 * GET  /api/v1/admin/products                  审核队列（跨店铺，status 默认 pending）
 * GET  /api/v1/admin/products/{id}             审核详情（资料 + 全部媒体 + 审核历史）
 * POST /api/v1/admin/products/{id}/audit       {decision: approve|reject, note}
 * </pre>
 *
 * <p><b>为什么列表不在 {@code /merchant/**}</b>：审核是平台行为，管理员不属于任何店铺，
 * 放匠人域会让 {@code ShopGuard} 的成员校验把管理员挡在外面（404）。
 *
 * <p><b>为什么没有"直接改状态"的接口</b>：{@code on_sale} 只能由本控制器的 approve 置位，
 * 商家侧 {@code POST /products/{id}/status} 对 {@code to=on_sale} 恒返回 409。
 */
@RestController
@RequestMapping("/api/v1/admin/products")
public class AdminProductAuditController {

    private final ProductAuditService service;

    public AdminProductAuditController(ProductAuditService service) {
        this.service = service;
    }

    /**
     * 审核队列。
     *
     * @param status  draft / pending / on_sale / off_shelf / rejected；空 = 全部
     * @param keyword 标题 / 作品编号 / 店铺名 模糊匹配
     * @param shopId  可选，只看某家店
     */
    @GetMapping
    public ApiResponse<PageResult<ProductManageVO>> list(
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) Long shopId,
            @RequestParam(required = false, defaultValue = "1") int page,
            @RequestParam(name = "page_size", required = false, defaultValue = "20") int pageSize) {

        ProductAuditQuery query = new ProductAuditQuery();
        query.setStatus(status);
        query.setKeyword(keyword);
        query.setShopId(shopId);
        query.setPage(page);
        query.setPageSize(pageSize);
        return ApiResponse.ok(service.list(query));
    }

    @GetMapping("/{id}")
    public ApiResponse<ProductManageVO> detail(@PathVariable long id) {
        return ApiResponse.ok(service.detail(id));
    }

    /**
     * 审核决策。
     *
     * <p>{@code decision=approve} → {@code pending → on_sale}；
     * {@code decision=reject} → {@code pending → rejected}，{@code note} 必填。
     * 非 {@code pending} 源状态 → 409/40901（含重复审核、并发审核、未经提审直接上架）。
     */
    @PostMapping("/{id}/audit")
    public ApiResponse<ProductManageVO> audit(@PathVariable long id,
                                              @RequestBody(required = false) Map<String, Object> body) {
        return ApiResponse.ok(service.decide(id, ProductAuditRequest.from(body)));
    }
}
