package com.zhichi.zhichibackend.module.product.controller;

import com.zhichi.zhichibackend.common.api.ApiResponse;
import com.zhichi.zhichibackend.common.api.PageResult;
import com.zhichi.zhichibackend.module.product.dto.ProductQuery;
import com.zhichi.zhichibackend.module.product.service.ProductQueryService;
import com.zhichi.zhichibackend.module.product.vo.ProductVO;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 商品（作品）查询接口。
 *
 * <p>路径与参数名严格对齐小程序 repositories/catalog.repository.js：
 * <pre>
 * GET /api/v1/products            列表（scene/vessel/craft/craft_sub/region/shop_id/keyword/sort/page/page_size）
 * GET /api/v1/products/{id}       详情
 * GET /api/v1/products/similar    相似推荐（base_ids/exclude_ids/limit）
 * GET /api/v1/products/{id}/related  同款相关（limit）
 * </pre>
 */
@RestController
@RequestMapping("/api/v1/products")
public class ProductController {

    private final ProductQueryService productService;

    public ProductController(ProductQueryService productService) {
        this.productService = productService;
    }

    @GetMapping
    public ApiResponse<PageResult<ProductVO>> list(
            @RequestParam(required = false) String scene,
            @RequestParam(required = false) String vessel,
            @RequestParam(required = false) String craft,
            @RequestParam(name = "craft_sub", required = false) String craftSub,
            @RequestParam(required = false) String region,
            @RequestParam(name = "shop_id", required = false) String shopId,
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
        query.setShopId(shopId);
        query.setKeyword(keyword);
        query.setSort(sort);
        query.setPage(page);
        query.setPageSize(pageSize);

        return ApiResponse.ok(productService.list(query));
    }

    @GetMapping("/similar")
    public ApiResponse<List<ProductVO>> similar(
            @RequestParam(name = "base_ids", required = false) String baseIds,
            @RequestParam(name = "exclude_ids", required = false) String excludeIds,
            @RequestParam(required = false, defaultValue = "6") int limit) {

        return ApiResponse.ok(productService.similar(
                ProductQueryService.parseIds(baseIds),
                ProductQueryService.parseIds(excludeIds),
                limit));
    }

    @GetMapping("/{id}")
    public ApiResponse<ProductVO> detail(@PathVariable Long id) {
        return ApiResponse.ok(productService.detail(id));
    }

    @GetMapping("/{id}/related")
    public ApiResponse<List<ProductVO>> related(@PathVariable Long id,
                                                @RequestParam(required = false, defaultValue = "6") int limit) {
        return ApiResponse.ok(productService.related(id, limit));
    }
}
