package com.zhichi.zhichibackend.module.cart.dto;

import com.zhichi.zhichibackend.common.exception.BizException;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 整单覆盖（{@code PUT /cart}）：{@code {items: [{id?, product_id?, quantity?, selected?}]}}。
 *
 * <p>为什么需要它：前端「全选 / 取消全选」和「下单后移除已结算商品」是**批量**语义，
 * 逐行 PATCH 会产生 N 次请求且中途失败会留下半更新状态。
 *
 * <p>语义：请求体里的 {@code items} 就是期望的车内内容。
 * <ul>
 *   <li>带 {@code id} 的行：必须是**我的**车里的行，按 {@code quantity/selected} 更新；</li>
 *   <li>带 {@code product_id} 且车内没有该作品的行：新增一行（作品仍走同一套校验）；</li>
 *   <li>没出现在请求体里的行：删除。</li>
 * </ul>
 * 不认识的行 id（别人的、已删除的）**静默跳过**而不是报错：这是同步语义，
 * 多端同时操作时把整单打回 409 只会让前端卡死在重试上；跳过既不泄露"该 id 存在"，
 * 也不会误改他人数据。
 */
public final class CartReplaceRequest {

    private static final Set<String> ALLOWED_ITEM_KEYS = Set.of("id", "product_id", "quantity", "selected");

    private static final Set<String> ALLOWED_KEYS = Set.of("items");

    /** 一次覆盖的最大行数：防御性上限，正常车不会超过 100 行。 */
    private static final int MAX_ITEMS = 100;

    private final List<Item> items;

    private CartReplaceRequest(List<Item> items) {
        this.items = items;
    }

    public static CartReplaceRequest from(Map<String, Object> body) {
        if (body == null) {
            throw BizException.invalidParam("请提供 items");
        }
        for (String key : body.keySet()) {
            if (!ALLOWED_KEYS.contains(key)) {
                throw BizException.invalidParam("不支持的字段：" + key);
            }
        }
        Object raw = body.get("items");
        if (!(raw instanceof List<?> list)) {
            throw BizException.invalidParam("items 必须为数组");
        }
        if (list.size() > MAX_ITEMS) {
            throw BizException.invalidParam("一次最多同步 " + MAX_ITEMS + " 行");
        }

        List<Item> items = new ArrayList<>(list.size());
        for (Object entry : list) {
            if (!(entry instanceof Map<?, ?> map)) {
                throw BizException.invalidParam("items 的元素必须为对象");
            }
            items.add(Item.from(map));
        }
        return new CartReplaceRequest(items);
    }

    public List<Item> getItems() {
        return items;
    }

    /** 一行：行 id 与作品 id 至少给一个。 */
    public static final class Item {

        private final Long rowId;
        private final Long productId;
        private final int quantity;
        private final boolean selected;

        private Item(Long rowId, Long productId, int quantity, boolean selected) {
            this.rowId = rowId;
            this.productId = productId;
            this.quantity = quantity;
            this.selected = selected;
        }

        private static Item from(Map<?, ?> map) {
            for (Object key : map.keySet()) {
                if (!ALLOWED_ITEM_KEYS.contains(String.valueOf(key))) {
                    throw BizException.invalidParam("不支持的字段：items." + key);
                }
            }
            Long rowId = optionalId(map.get("id"));
            Long productId = optionalId(map.get("product_id"));
            if (rowId == null && productId == null) {
                throw BizException.invalidParam("items 每行必须带 id 或 product_id");
            }
            int quantity = map.containsKey("quantity")
                    ? CartAddRequest.parseQuantity(map.get("quantity")) : 1;
            boolean selected = true;
            if (map.containsKey("selected")) {
                Object v = map.get("selected");
                if (!(v instanceof Boolean b)) {
                    throw BizException.invalidParam("selected 必须为布尔值");
                }
                selected = b;
            }
            return new Item(rowId, productId, quantity, selected);
        }

        private static Long optionalId(Object raw) {
            if (raw == null) {
                return null;
            }
            String text = String.valueOf(raw).trim();
            if (text.isEmpty()) {
                return null;
            }
            try {
                long id = Long.parseLong(text);
                return id > 0 ? id : null;
            } catch (NumberFormatException e) {
                throw BizException.invalidParam("id 必须为数字：" + text);
            }
        }

        public Long getRowId() {
            return rowId;
        }

        public Long getProductId() {
            return productId;
        }

        public int getQuantity() {
            return quantity;
        }

        public boolean getSelected() {
            return selected;
        }
    }
}
