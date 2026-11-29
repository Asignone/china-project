package com.zhichi.zhichibackend.module.cart.dto;

import com.zhichi.zhichibackend.common.exception.BizException;

import java.util.Map;
import java.util.Set;

/**
 * 改行参数（{@code PATCH /cart/items/{id}}）：{@code {quantity?, selected?}}。
 *
 * <p>两个字段都可缺省；都缺省时按 400 处理（没有要改的字段，返回成功会让前端误以为生效）。
 * 数量为 0 或负数**不会**被解释成"删除"——删除必须走 {@code DELETE}，
 * 否则同一个语义有两种实现，前端提示与实际结果容易不一致。
 */
public final class CartItemPatch {

    private static final Set<String> ALLOWED_KEYS = Set.of("quantity", "selected");

    private final boolean quantityPresent;
    private final int quantity;

    private final boolean selectedPresent;
    private final boolean selected;

    private CartItemPatch(boolean quantityPresent, int quantity,
                          boolean selectedPresent, boolean selected) {
        this.quantityPresent = quantityPresent;
        this.quantity = quantity;
        this.selectedPresent = selectedPresent;
        this.selected = selected;
    }

    public static CartItemPatch from(Map<String, Object> body) {
        if (body == null || body.isEmpty()) {
            throw BizException.invalidParam("请指定要修改的字段");
        }
        for (String key : body.keySet()) {
            if (!ALLOWED_KEYS.contains(key)) {
                throw BizException.invalidParam("不支持的字段：" + key);
            }
        }

        boolean quantityPresent = body.containsKey("quantity");
        int quantity = quantityPresent ? CartAddRequest.parseQuantity(body.get("quantity")) : 0;

        boolean selectedPresent = body.containsKey("selected");
        boolean selected = false;
        if (selectedPresent) {
            Object v = body.get("selected");
            if (!(v instanceof Boolean b)) {
                throw BizException.invalidParam("selected 必须为布尔值");
            }
            selected = b;
        }

        if (!quantityPresent && !selectedPresent) {
            throw BizException.invalidParam("请指定要修改的字段");
        }
        return new CartItemPatch(quantityPresent, quantity, selectedPresent, selected);
    }

    public boolean isQuantityPresent() {
        return quantityPresent;
    }

    public int getQuantity() {
        return quantity;
    }

    public boolean isSelectedPresent() {
        return selectedPresent;
    }

    public boolean getSelected() {
        return selected;
    }
}
