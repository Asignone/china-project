package com.zhichi.zhichibackend.module.favorite.dto;

import com.zhichi.zhichibackend.common.exception.BizException;

import java.util.Map;
import java.util.Set;

/**
 * 收藏参数（{@code POST /favorites}）：{@code {target_type, target_id}}。
 *
 * <p>{@code target_type} 只有两个取值：{@code product} / {@code shop}（与
 * {@code user_favorite.target_type} 列注释一致）。
 *
 * <p>{@code target_id} 用字符串接：店铺的对外标识是 {@code shop_no}（形如 {@code S1}），
 * 作品也用 {@code id}（数字）。归属解析（编号 → 内部主键）在服务层完成，
 * 客户端**不能**通过传别的用户相关字段影响归属——{@code userId} 不在白名单里，出现即 400。
 */
public final class FavoriteAddRequest {

    public static final String TYPE_PRODUCT = "product";
    public static final String TYPE_SHOP = "shop";

    private static final Set<String> ALLOWED_KEYS = Set.of("target_type", "target_id");

    private final String targetType;
    private final String targetId;

    private FavoriteAddRequest(String targetType, String targetId) {
        this.targetType = targetType;
        this.targetId = targetId;
    }

    public static FavoriteAddRequest from(Map<String, Object> body) {
        if (body == null || body.isEmpty()) {
            throw BizException.invalidParam("请指定收藏对象");
        }
        for (String key : body.keySet()) {
            if (!ALLOWED_KEYS.contains(key)) {
                throw BizException.invalidParam("不支持的字段：" + key);
            }
        }

        Object rawType = body.get("target_type");
        String type = rawType == null ? "" : String.valueOf(rawType).trim().toLowerCase();
        if (!TYPE_PRODUCT.equals(type) && !TYPE_SHOP.equals(type)) {
            throw BizException.invalidParam("target_type 只支持 product / shop");
        }

        Object rawId = body.get("target_id");
        String id = rawId == null ? "" : String.valueOf(rawId).trim();
        if (id.isEmpty()) {
            throw BizException.invalidParam("请指定收藏对象");
        }
        if (id.length() > 32) {
            throw BizException.invalidParam("target_id 不合法");
        }
        return new FavoriteAddRequest(type, id);
    }

    public String getTargetType() {
        return targetType;
    }

    public String getTargetId() {
        return targetId;
    }
}
