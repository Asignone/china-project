package com.zhichi.zhichibackend.module.admin.mapper;

import lombok.Data;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 平台后台 · 工作台统计（只读聚合）。
 *
 * <p><b>为什么不复用各模块的分页接口去凑数字</b>：分页接口的 {@code total} 只覆盖该模块
 * 自己的筛选条件（例如作品审核队列默认 {@code status=pending}），拿它当"在售作品数"会错；
 * 而且工作台一次要 15+ 个数字，逐个请求会让首屏发十几个 HTTP。
 * 这里用<b>一条</b>带子查询的 SELECT 拿到首屏全部计数——后台访问量低，
 * 单次多子查询的代价远小于十几个往返。
 *
 * <p><b>口径</b>：所有计数都排除软删（{@code deleted_at IS NULL}）；
 * "今日"按自然日 00:00 起算；"超时未付"与惰性关单同一判定。
 */
@Mapper
public interface AdminDashboardMapper {

    Stats selectStats(@Param("todayStart") LocalDateTime todayStart,
                      @Param("now") LocalDateTime now);

    @Data
    class Stats {
        private Long accountsTotal;
        private Long accountsActive;
        private Long accountsToday;
        private Long artisansTotal;
        private Long shopsTotal;
        private Long shopsActive;
        private Long applicationsPending;
        private Long qualificationsPending;
        private Long productsPending;
        private Long productsOnSale;
        private Long ordersUnpaid;
        private Long ordersPaid;
        private Long ordersShipped;
        private Long ordersToday;
        private BigDecimal paidToday;
        private Long ordersOverdue;
        private Long aftersalesOpen;
        private Long disputesOpen;
        private Long riskFlagsOpen;
    }
}
