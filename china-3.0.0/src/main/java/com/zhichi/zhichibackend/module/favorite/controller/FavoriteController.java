package com.zhichi.zhichibackend.module.favorite.controller;

import com.zhichi.zhichibackend.common.api.ApiResponse;
import com.zhichi.zhichibackend.common.auth.Identity;
import com.zhichi.zhichibackend.common.exception.BizException;
import com.zhichi.zhichibackend.module.favorite.dto.FavoriteAddRequest;
import com.zhichi.zhichibackend.module.favorite.service.FavoriteService;
import com.zhichi.zhichibackend.module.favorite.vo.FavoriteShopVO;
import com.zhichi.zhichibackend.module.favorite.vo.FavoriteWorkVO;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/**
 * 收藏（作品 / 店铺）。路径对齐 {@code repositories/favorite.repository.js}：
 * <pre>
 * GET    /api/v1/favorites                 列表（?target_type=product|shop，缺省 product）
 * POST   /api/v1/favorites                 添加 {target_type, target_id}（幂等）
 * GET    /api/v1/favorites/product/{id}    是否已收藏 → {favorited}
 * DELETE /api/v1/favorites/product/{id}    取消（幂等）
 * GET    /api/v1/favorites/shop/{sid}      是否已收藏 → {favorited}（sid 可为 S1 或内部 id）
 * DELETE /api/v1/favorites/shop/{sid}      取消（幂等）
 * </pre>
 *
 * <p><b>安全边界</b>：归属只来自已验签身份；{@code userId} 不在请求白名单内，出现即 400。
 * 他人的收藏在本模块完全不可见——没有"按用户查收藏"的接口，也没有可按 userId 过滤的参数。
 *
 * <p>{@code target_type} 缺省取 {@code product}：契约里 {@code GET /favorites} 是不带参数的，
 * 直接 400 会让"只想知道收藏了什么"的调用方拿到参数错误，而作品是主列表。
 */
@RestController
@RequestMapping("/api/v1/favorites")
public class FavoriteController {

    private final FavoriteService favoriteService;
    private final Identity identity;

    public FavoriteController(FavoriteService favoriteService, Identity identity) {
        this.favoriteService = favoriteService;
        this.identity = identity;
    }

    @GetMapping
    public ApiResponse<List<?>> list(@RequestParam(name = "target_type", required = false) String targetType) {
        long userId = identity.id();
        String type = targetType == null || targetType.isBlank()
                ? FavoriteAddRequest.TYPE_PRODUCT
                : targetType.trim().toLowerCase();
        if (FavoriteAddRequest.TYPE_SHOP.equals(type)) {
            return ApiResponse.ok(favoriteService.listShops(userId));
        }
        if (!FavoriteAddRequest.TYPE_PRODUCT.equals(type)) {
            // 未知取值按 400 明确拒绝，不静默退回作品列表（否则前端拿到"串了类型"的数据还以为成功）
            throw BizException.invalidParam("target_type 只支持 product / shop");
        }
        return ApiResponse.ok(favoriteService.listWorks(userId));
    }

    @PostMapping
    public ApiResponse<Boolean> add(@RequestBody(required = false) Map<String, Object> body) {
        FavoriteAddRequest request = FavoriteAddRequest.from(body);
        return ApiResponse.ok(favoriteService.add(identity.id(), request));
    }

    @GetMapping("/product/{id}")
    public ApiResponse<Map<String, Object>> hasProduct(@PathVariable String id) {
        return ApiResponse.ok(Map.of("favorited", favoriteService.hasProduct(identity.id(), id)));
    }

    @DeleteMapping("/product/{id}")
    public ApiResponse<Boolean> removeProduct(@PathVariable String id) {
        return ApiResponse.ok(favoriteService.removeProduct(identity.id(), id));
    }

    @GetMapping("/shop/{sid}")
    public ApiResponse<Map<String, Object>> hasShop(@PathVariable String sid) {
        return ApiResponse.ok(Map.of("favorited", favoriteService.hasShop(identity.id(), sid)));
    }

    @DeleteMapping("/shop/{sid}")
    public ApiResponse<Boolean> removeShop(@PathVariable String sid) {
        return ApiResponse.ok(favoriteService.removeShop(identity.id(), sid));
    }
}
