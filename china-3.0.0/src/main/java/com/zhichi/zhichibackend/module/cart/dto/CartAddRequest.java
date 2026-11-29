package com.zhichi.zhichibackend.module.cart.dto;

import com.zhichi.zhichibackend.common.exception.BizException;

import java.util.Map;
import java.util.Set;

/**
 * 加购参数（{@code POST /cart/items}）：{@code {product_id, quantity?}}。
 *
 * <p>只接受这两个键。前端过去会在 body 里带 title / price / cover 等展示快照
 * （{@code repositories/cart.repository.js} 的 local 实现需要它们），
 * 服务端**一律拒绝**这类字段：价格与标题以 MySQL 为准，接受前端传值等于把成交价交给客户端。
 */
public final class CartAddRequest {

    private static final Set<String> ALLOWED_KEYS = Set.of("product_id", "quantity");

    /** 单行数量上限：与页面步进器上限（20）留出余量，防脚本刷。 */
    public static final int MAX_QUANTITY = 99;

    private final long productId;
    private final int quantity;

    private CartAddRequest(long productId, int quantity) {
        this.productId = productId;
        this.quantity = quantity;
    }

    public static CartAddRequest from(Map<String, Object> body) {
        if (body == null || body.isEmpty()) {
            throw BizException.invalidParam("请指定要加入购物车的作品");
        }
        for (String key : body.keySet()) {
            if (!ALLOWED_KEYS.contains(key)) {
                throw BizException.invalidParam("不支持的字段：" + key);
            }
        }
        long productId = parseId(body.get("product_id"));
        int quantity = body.containsKey("quantity") ? parseQuantity(body.get("quantity")) : 1;
        return new CartAddRequest(productId, quantity);
    }

    /** 作品 id：正整数字符串或数字都接受（前端有时传字符串）。 */
    private static long parseId(Object raw) {
        if (raw == null) {
            throw BizException.invalidParam("请指定要加入购物车的作品");
        }
        long id;
        try {
            id = Long.parseLong(String.valueOf(raw).trim());
        } catch (NumberFormatException e) {
            throw BizException.notFound("作品");
        }
        if (id <= 0) {
            throw BizException.notFound("作品");
        }
        return id;
    }

    public static int parseQuantity(Object raw) {
        if (raw == null) {
            throw BizException.invalidParam("请指定数量");
        }
        int quantity;
        try {
            quantity = Integer.parseInt(String.valueOf(raw).trim());
        } catch (NumberFormatException e) {
            throw BizException.invalidParam("数量必须为整数");
        }
        if (quantity < 1) {
            throw BizException.invalidParam("数量至少为 1 件");
        }
        if (quantity > MAX_QUANTITY) {
            throw BizException.invalidParam("单件作品一次最多 " + MAX_QUANTITY + " 件");
        }
        return quantity;
    }

    public long getProductId() {
        return productId;
    }

    public int getQuantity() {
        return quantity;
    }
}
