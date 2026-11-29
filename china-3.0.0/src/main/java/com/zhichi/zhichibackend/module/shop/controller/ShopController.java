package com.zhichi.zhichibackend.module.shop.controller;

import com.zhichi.zhichibackend.common.api.ApiResponse;
import com.zhichi.zhichibackend.common.api.PageResult;
import com.zhichi.zhichibackend.module.product.dto.ProductQuery;
import com.zhichi.zhichibackend.module.product.vo.ProductVO;
import com.zhichi.zhichibackend.module.shop.service.ShopProfileService;
import com.zhichi.zhichibackend.module.shop.service.ShopService;
import com.zhichi.zhichibackend.module.shop.vo.ShopProfileVO;
import com.zhichi.zhichibackend.module.shop.vo.ShopVO;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 店铺查询接口。路径对齐小程序 repositories/shop.repository.js：
 * <pre>
 * GET /api/v1/shops                     店铺列表（artisan=匠人姓名 兼容旧契约）
 * GET /api/v1/shops/{sid}               店铺详情
 * GET /api/v1/shops/{sid}/products      店内作品
 * GET /api/v1/shops/{sid}/profile       店铺形象（P1，公开；无 token 可读）
 * </pre>
 */
@RestController
@RequestMapping("/api/v1/shops")
public class ShopController {

    private final ShopService shopService;
    private final ShopProfileService shopProfileService;

    public ShopController(ShopService shopService, ShopProfileService shopProfileService) {
        this.shopService = shopService;
        this.shopProfileService = shopProfileService;
    }

    /**
     * 店铺形象（P1）。
     *
     * <p>公开读，口径与 {@code GET /shops/{sid}} 一致：仅 {@code status='active'} 且非测试店；
     * 其它情况一律 404（不确认"这家店存在但不可见"）。管理端编辑请走
     * {@code GET /merchant/shops/{sid}/profile}（需成员身份，允许测试店）。
     */
    @GetMapping("/{sid}/profile")
    public ApiResponse<ShopProfileVO> profile(@PathVariable String sid) {
        return ApiResponse.ok(shopProfileService.publicProfile(sid));
    }

    @GetMapping
    public ApiResponse<List<ShopVO>> list(@RequestParam(required = false) String artisan) {
        return ApiResponse.ok(shopService.list(artisan));
    }

    @GetMapping("/{sid}")
    public ApiResponse<ShopVO> detail(@PathVariable String sid) {
        return ApiResponse.ok(shopService.detail(sid));
    }

    @GetMapping("/{sid}/products")
    public ApiResponse<PageResult<ProductVO>> products(
            @PathVariable String sid,
            @RequestParam(required = false) String scene,
            @RequestParam(required = false) String vessel,
            @RequestParam(required = false) String craft,
            @RequestParam(name = "craft_sub", required = false) String craftSub,
            @RequestParam(required = false) String region,
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) String sort,
            @RequestParam(required = false, defaultValue = "1") int page,
            @RequestParam(name = "page_size", required = false, defaultValue = "50") int pageSize) {

        ProductQuery query = new ProductQuery();
        query.setScene(scene);
        query.setVessel(vessel);
        query.setCraft(craft);
        query.setCraftSub(craftSub);
        query.setRegion(region);
        query.setKeyword(keyword);
        query.setSort(sort);
        query.setPage(page);
        query.setPageSize(pageSize);

        return ApiResponse.ok(shopService.products(sid, query));
    }
}
