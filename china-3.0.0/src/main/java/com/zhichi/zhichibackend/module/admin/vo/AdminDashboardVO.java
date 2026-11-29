package com.zhichi.zhichibackend.module.admin.vo;

import lombok.Data;

import java.math.BigDecimal;

/**
 * 工作台首屏数据。
 *
 * <p>分四组而非一个大平铺对象，是为了让前端"哪一组失败/为空"有明确边界：
 * 账号、商家、待办、交易各自独立，页面按组渲染，不再靠字段名猜归属。
 *
 * <p><b>只有计数与已存在金额，没有趋势、增长率、同比环比</b>：这些需要历史快照表，
 * 库里没有；用当日数字反推趋势属于编造。前端因此不画折线图。
 */
@Data
public class AdminDashboardVO {

    private Accounts accounts = new Accounts();
    private Shops shops = new Shops();
    private Todo todo = new Todo();
    private Trade trade = new Trade();

    @Data
    public static class Accounts {
        private long total;
        private long active;
        private long today;
        /** 持有 artisan 角色的账号数（即"匠人"口径，不是"有店铺"） */
        private long artisans;
    }

    @Data
    public static class Shops {
        private long total;
        private long active;
    }

    /** 待处理事项：每一项都对应一个具体后台页面，前端可直接做成跳转入口。 */
    @Data
    public static class Todo {
        private long applicationsPending;
        private long qualificationsPending;
        private long productsPending;
        private long ordersUnpaid;
        private long ordersOverdue;
        private long aftersalesOpen;
        private long disputesOpen;
        private long riskFlagsOpen;
    }

    @Data
    public static class Trade {
        private long ordersPaid;
        private long ordersShipped;
        private long ordersToday;
        private BigDecimal paidToday = BigDecimal.ZERO;
        private long productsOnSale;
    }
}
