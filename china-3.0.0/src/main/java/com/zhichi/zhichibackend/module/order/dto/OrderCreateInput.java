package com.zhichi.zhichibackend.module.order.dto;

import com.zhichi.zhichibackend.common.exception.BizException;
import com.zhichi.zhichibackend.common.exception.ErrorCode;
import com.zhichi.zhichibackend.config.OrderProperties;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * 下单入参（W6-4，{@code POST /orders}）。
 *
 * <p><b>只接受"选择"，不接受"金额"</b>：请求体里没有 price / amount / discount / total 之类的键，
 * 出现即 400。这是"服务端计价"的强制边界——即使前端算错，也不会变成库里的实付金额。
 *
 * <p><b>Q-04 已批准：带 {@code status} 一律 400/40001</b>（不是忽略）。理由：静默忽略会让
 * 前端（旧版本把 {@code status:'paid'} 写死在草稿里）以为"下单即支付"成功，
 * 而这正是 W6 要废除的行为（F-05）。
 *
 * <p>字段：
 * <pre>
 * {
 *   "client_request_id": "7b0f…（1–64 位，[A-Za-z0-9_-]，必填）",
 *   "items": [{"product_id": 1001, "quantity": 1}],
 *   "address_id": 12,
 *   "coupon_id": 34,          // 可选，user_coupon.id
 *   "buyer_note": "尽快发货"   // 可选
 * }
 * </pre>
 */
public final class OrderCreateInput {

    private static final Set<String> ALLOWED_KEYS = Set.of(
            "client_request_id", "items", "address_id", "coupon_id", "buyer_note");

    /** Q-02 已批准：1–64 位，字符集 [A-Za-z0-9_-]。 */
    private static final Pattern REQUEST_ID = Pattern.compile("^[A-Za-z0-9_-]{1,64}$");

    private static final int NOTE_MAX = 255;

    private final String clientRequestId;
    private final List<Line> items;
    private final long addressId;
    private final Long couponId;
    private final String buyerNote;

    private OrderCreateInput(String clientRequestId, List<Line> items, long addressId,
                             Long couponId, String buyerNote) {
        this.clientRequestId = clientRequestId;
        this.items = List.copyOf(items);
        this.addressId = addressId;
        this.couponId = couponId;
        this.buyerNote = buyerNote;
    }

    /** 一行商品：只接受作品 id 与数量。 */
    public record Line(long productId, int quantity) {
    }

    @SuppressWarnings("unchecked")
    public static OrderCreateInput from(Map<String, Object> body, OrderProperties props) {
        if (body == null || body.isEmpty()) {
            throw BizException.invalidParam("请求体为空");
        }
        // Q-04：显式拒绝 status（先判，给出可读文案，而不是落入"不支持的字段"）
        if (body.containsKey("status")) {
            throw BizException.invalidParam(
                    "下单不接受 status 字段：订单初始状态固定为 unpaid，支付状态只能由支付流程变更");
        }
        for (String key : body.keySet()) {
            if (!ALLOWED_KEYS.contains(key)) {
                throw BizException.invalidParam("不支持的字段：" + key);
            }
        }

        Object rawRequestId = body.get("client_request_id");
        String requestId = rawRequestId == null ? null : String.valueOf(rawRequestId).trim();
        if (requestId == null || requestId.isEmpty()) {
            throw BizException.invalidParam("缺少 client_request_id（下单幂等键，必填）");
        }
        if (!REQUEST_ID.matcher(requestId).matches()) {
            throw BizException.invalidParam("client_request_id 只能由 1–64 位字母、数字、下划线或连字符组成");
        }

        Object rawItems = body.get("items");
        if (!(rawItems instanceof List<?> list) || list.isEmpty()) {
            throw BizException.invalidParam("items 不能为空");
        }
        if (list.size() > props.getMaxItems()) {
            throw BizException.invalidParam("单笔订单最多 " + props.getMaxItems() + " 件商品");
        }
        List<Line> lines = new ArrayList<>(list.size());
        Set<Long> seen = new LinkedHashSet<>();
        for (Object item : list) {
            if (!(item instanceof Map<?, ?> map)) {
                throw BizException.invalidParam("items 每项必须是 {product_id, quantity}");
            }
            for (Object key : map.keySet()) {
                String k = String.valueOf(key);
                if (!"product_id".equals(k) && !"quantity".equals(k)) {
                    throw BizException.invalidParam("items 不支持的字段：" + k);
                }
            }
            long productId = positiveLong(map.get("product_id"), "product_id");
            int quantity = positiveInt(map.get("quantity"), "quantity");
            if (quantity > props.getMaxQuantityPerLine()) {
                throw BizException.invalidParam("单件商品最多购买 " + props.getMaxQuantityPerLine() + " 件");
            }
            if (!seen.add(productId)) {
                throw BizException.invalidParam("items 中存在重复作品：" + productId);
            }
            lines.add(new Line(productId, quantity));
        }

        long addressId = positiveLong(body.get("address_id"), "address_id");
        Long couponId = body.get("coupon_id") == null ? null
                : positiveLong(body.get("coupon_id"), "coupon_id");
        String note = body.get("buyer_note") == null ? "" : String.valueOf(body.get("buyer_note")).trim();
        if (note.length() > NOTE_MAX) {
            throw new BizException(ErrorCode.INVALID_PARAM, "买家留言不能超过 " + NOTE_MAX + " 个字符");
        }

        return new OrderCreateInput(requestId, lines, addressId, couponId, note);
    }

    private static long positiveLong(Object value, String field) {
        if (value == null) {
            throw BizException.invalidParam("缺少 " + field);
        }
        long parsed;
        try {
            parsed = value instanceof Number n ? n.longValue() : Long.parseLong(String.valueOf(value).trim());
        } catch (NumberFormatException e) {
            throw BizException.invalidParam(field + " 必须是正整数");
        }
        if (parsed <= 0) {
            throw BizException.invalidParam(field + " 必须是正整数");
        }
        return parsed;
    }

    private static int positiveInt(Object value, String field) {
        int parsed;
        try {
            parsed = value instanceof Number n ? n.intValue() : Integer.parseInt(String.valueOf(value).trim());
        } catch (NumberFormatException e) {
            throw BizException.invalidParam(field + " 必须是正整数");
        }
        if (parsed <= 0) {
            throw BizException.invalidParam(field + " 必须是正整数");
        }
        return parsed;
    }

    public String getClientRequestId() {
        return clientRequestId;
    }

    public List<Line> getItems() {
        return items;
    }

    public long getAddressId() {
        return addressId;
    }

    public Long getCouponId() {
        return couponId;
    }

    public String getBuyerNote() {
        return buyerNote;
    }
}
