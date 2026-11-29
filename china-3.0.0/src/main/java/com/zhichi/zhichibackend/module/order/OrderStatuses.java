package com.zhichi.zhichibackend.module.order;

import java.util.Set;

/**
 * 订单状态字典（F-01 唯一来源）。
 *
 * <p>为什么单独一个类：契约、服务层校验、列表筛选参数三处都要用同一份集合，
 * 各写一份 {@code Set.of(...)} 迟早漂移（历史上前端就出现过 {@code done}/{@code afterSale}）。
 * 这里只放常量，不含行为，任何一方都只能引用、不能扩展。
 */
public final class OrderStatuses {

    public static final Set<String> ALL = Set.of(
            "unpaid", "paid", "shipped", "completed", "cancelled", "refunding", "closed");

    private OrderStatuses() {
    }

    public static boolean isKnown(String status) {
        return status != null && ALL.contains(status);
    }
}
