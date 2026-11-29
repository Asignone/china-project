package com.zhichi.zhichibackend.module.cart.controller;

import com.zhichi.zhichibackend.common.api.ApiResponse;
import com.zhichi.zhichibackend.common.auth.Identity;
import com.zhichi.zhichibackend.common.exception.BizException;
import com.zhichi.zhichibackend.module.cart.dto.CartAddRequest;
import com.zhichi.zhichibackend.module.cart.dto.CartItemPatch;
import com.zhichi.zhichibackend.module.cart.dto.CartReplaceRequest;
import com.zhichi.zhichibackend.module.cart.service.CartService;
import com.zhichi.zhichibackend.module.cart.vo.CartVO;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * 购物车。路径对齐 {@code repositories/cart.repository.js}：
 * <pre>
 * GET    /api/v1/cart              我的车（含实时价格）
 * PUT    /api/v1/cart              整单覆盖（全选 / 下单后移除已结算）
 * DELETE /api/v1/cart              清空
 * POST   /api/v1/cart/items        加购 {product_id, quantity?}
 * PATCH  /api/v1/cart/items/{id}   改数量 / 勾选 {quantity?, selected?}
 * DELETE /api/v1/cart/items/{id}   移除一行
 * </pre>
 *
 * <p><b>安全边界</b>：归属只来自已验签身份；{@code userId} 若出现在请求体里会被 DTO 拒绝
 * （400/40001）。行 id 必须同时命中"我的车"（SQL 里 {@code cart_id} 与行 id 双条件），
 * 因此他人行 id 一律 404。
 *
 * <p><b>不做的事</b>：不生成订单、不预占或扣减库存、不接受前端传入金额。
 */
@RestController
@RequestMapping("/api/v1/cart")
public class CartController {

    private final CartService cartService;
    private final Identity identity;

    public CartController(CartService cartService, Identity identity) {
        this.cartService = cartService;
        this.identity = identity;
    }

    @GetMapping
    public ApiResponse<CartVO> get() {
        return ApiResponse.ok(cartService.get(identity.id()));
    }

    @PutMapping
    public ApiResponse<CartVO> replace(@RequestBody(required = false) Map<String, Object> body) {
        CartReplaceRequest request = CartReplaceRequest.from(body);
        return ApiResponse.ok(cartService.replace(identity.id(), request));
    }

    @DeleteMapping
    public ApiResponse<CartVO> clear() {
        return ApiResponse.ok(cartService.clear(identity.id()));
    }

    @PostMapping("/items")
    public ApiResponse<CartVO> addItem(@RequestBody(required = false) Map<String, Object> body) {
        CartAddRequest request = CartAddRequest.from(body);
        return ApiResponse.ok(cartService.addItem(identity.id(), request));
    }

    @PatchMapping("/items/{id}")
    public ApiResponse<CartVO> updateItem(@PathVariable String id,
                                          @RequestBody(required = false) Map<String, Object> body) {
        CartItemPatch patch = CartItemPatch.from(body);
        return ApiResponse.ok(cartService.patchItem(identity.id(), parseId(id), patch));
    }

    @DeleteMapping("/items/{id}")
    public ApiResponse<CartVO> removeItem(@PathVariable String id) {
        return ApiResponse.ok(cartService.removeItem(identity.id(), parseId(id)));
    }

    /** 路径 id 非数字按 404：与"这个行我操作不了"同一语义，避免用错误码探测 id 是否存在。 */
    private static long parseId(String raw) {
        try {
            return Long.parseLong(raw);
        } catch (NumberFormatException e) {
            throw BizException.notFound("购物车条目");
        }
    }
}
