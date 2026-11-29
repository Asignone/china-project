package com.zhichi.zhichibackend.module.catalog.controller;

import com.zhichi.zhichibackend.common.api.ApiResponse;
import com.zhichi.zhichibackend.module.catalog.service.CatalogService;
import com.zhichi.zhichibackend.module.catalog.vo.CatalogDictVO;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/catalog")
public class CatalogController {

    private final CatalogService catalogService;

    public CatalogController(CatalogService catalogService) {
        this.catalogService = catalogService;
    }

    /** 类目字典：场景 / 工艺 / 产区 / 材质烧成 / 匠人等级 / 器形 */
    @GetMapping("/categories")
    public ApiResponse<CatalogDictVO> categories() {
        return ApiResponse.ok(catalogService.dict());
    }
}
