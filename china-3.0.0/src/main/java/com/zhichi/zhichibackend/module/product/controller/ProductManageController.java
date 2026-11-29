package com.zhichi.zhichibackend.module.product.controller;

import com.zhichi.zhichibackend.common.api.ApiResponse;
import com.zhichi.zhichibackend.common.api.PageResult;
import com.zhichi.zhichibackend.module.product.dto.ProductManageQuery;
import com.zhichi.zhichibackend.module.product.service.ProductManageService;
import com.zhichi.zhichibackend.module.product.vo.ProductManageVO;
import org.springframework.web.bind.annotation.DeleteMapping;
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
 * 匠人端商品（作品）管理接口（P2）。
 *
 * <p><b>路径契约与小程序 {@code repositories/productAdmin.repository.js} 严格对齐</b>：
 * <pre>
 * GET    /merchant/shops/{sid}/products                管理端列表（全状态，按 sid）
 * GET    /merchant/shops/{sid}/products/{id}           管理端详情（编辑回填）
 * POST   /products                                    新建（shopId 在 body）
 * PATCH  /products/{id}                               编辑基础信息（shopId 在 body）
 * POST   /products/{id}/status  {shopId, to}          状态迁移（pending / off_shelf；on_sale 属 P3）
 * DELETE /products/{id}?shopId=                       删除草稿/驳回/下架件
 * GET    /products/{id}/profile                       作品装修读
 * PATCH  /products/{id}/profile                       作品装修写（媒体 key）
 * </pre>
 *
 * <p><b>为什么列表放在 {@code /merchant/**} 下</b>：C 端 {@code GET /products/{id}} 是 PUBLIC 路由，
 * 且 {@code {id}} 单段匹配；管理列表若写成 {@code GET /products/manage}，未登录请求会先命中 PUBLIC
 * 却在身份解析处抛 401，破坏"公共接口永不 401"的既有约定。放 {@code /merchant/**}（已是 ARTISAN 分区）
 * 由过滤器链一次性拦掉。
 *
 * <p><b>权限</b>：路由级只校验"是不是匠人"（ARTISAN / ADMIN）；"这家店 / 这个作品是不是你的"
 * 由 {@code ShopGuard} 在服务层判定，非成员一律 404（不确认资源存在）。
 */
@RestController
@RequestMapping("/api/v1")
public class ProductManageController {

    private final ProductManageService service;

    public ProductManageController(ProductManageService service) {
        this.service = service;
    }

    /* ============================================================
     * 1. 管理端读（按 sid）
     * ============================================================ */

    @GetMapping("/merchant/shops/{sid}/products")
    public ApiResponse<PageResult<ProductManageVO>> list(
            @PathVariable String sid,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false, defaultValue = "1") int page,
            @RequestParam(name = "page_size", required = false, defaultValue = "20") int pageSize) {

        ProductManageQuery query = new ProductManageQuery();
        query.setSid(sid);
        query.setStatus(status);
        query.setKeyword(keyword);
        query.setPage(page);
        query.setPageSize(pageSize);
        return ApiResponse.ok(service.list(query));
    }

    @GetMapping("/merchant/shops/{sid}/products/{id}")
    public ApiResponse<ProductManageVO> detail(@PathVariable String sid, @PathVariable long id) {
        return ApiResponse.ok(service.detail(id));
    }

    /* ============================================================
     * 2. 写
     * ============================================================ */

    @PostMapping("/products")
    public ApiResponse<ProductManageVO> create(@RequestBody(required = false) Map<String, Object> body) {
        return ApiResponse.ok(service.create(body));
    }

    @PatchMapping("/products/{id}")
    public ApiResponse<ProductManageVO> update(@PathVariable long id,
                                               @RequestBody(required = false) Map<String, Object> body) {
        return ApiResponse.ok(service.update(id, body));
    }

    /**
     * 状态迁移（商家侧）。
     *
     * <p>{@code to} 只接受 {@code pending}（提交审核）与 {@code off_shelf}（下架）。
     * {@code on_sale} 只能由 P3 平台审核置位，商家侧自设 {@code to=on_sale} 一律 409，
     * 避免"绕过审核直接发布"。
     */
    @PostMapping("/products/{id}/status")
    public ApiResponse<ProductManageVO> changeStatus(@PathVariable long id,
                                                     @RequestBody(required = false) Map<String, Object> body) {
        return ApiResponse.ok(service.changeStatus(id, body));
    }

    @DeleteMapping("/products/{id}")
    public ApiResponse<Void> delete(@PathVariable long id,
                                    @RequestBody(required = false) Map<String, Object> body) {
        // 前端 http.del 把 shopId 放在请求体；服务层按 requireProductOwner 从作品反查所属店铺，
        // 不信任请求体里的 shopId 作为身份依据（这里仅兼容两种传法，不参与归属判定）。
        service.delete(id);
        return ApiResponse.ok(null);
    }

    /* ============================================================
     * 3. 作品装修（P1 迁移过来的路由，P2 实装）
     * ============================================================ */

    @GetMapping("/products/{id}/profile")
    public ApiResponse<ProductManageVO> profile(@PathVariable long id) {
        return ApiResponse.ok(service.detail(id));
    }

    @PatchMapping("/products/{id}/profile")
    public ApiResponse<ProductManageVO> updateProfile(@PathVariable long id,
                                                      @RequestBody(required = false) Map<String, Object> body) {
        return ApiResponse.ok(service.updateProfile(id, body));
    }
}
