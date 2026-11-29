package com.zhichi.zhichibackend.config;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.time.Duration;

/**
 * 订单域参数（W6-4，{@code zhichi.order.*}）。
 *
 * <p><b>为什么把这些数放进配置而不是常量</b>：支付有效期（Q-03 批准为 30 分钟）必须能被
 * 验收脚本观察到——否则"超时关单"只能靠读代码相信。隔离实例用
 * {@code --zhichi.order.pay-expire=2s} 启动，就能在几秒内真实触发惰性关单。
 *
 * <p>约束：有效期必须为正；上限 7 天（防止误配成"永不超时"）。
 */
@Getter
@Setter
@Component
@ConfigurationProperties(prefix = "zhichi.order")
public class OrderProperties {

    /** 支付有效期（创建时间 + 该值 = pay_expire_at）。默认 30 分钟（Q-03 批准值）。 */
    private Duration payExpire = Duration.ofMinutes(30);

    /** 单笔订单最多商品行数（防御性上限，超过说明是脚本在刷）。 */
    private int maxItems = 50;

    /** 单行最大购买数量。 */
    private int maxQuantityPerLine = 99;

    public void validate() {
        if (payExpire == null || payExpire.isNegative() || payExpire.isZero()) {
            throw new IllegalStateException("zhichi.order.pay-expire 必须为正数");
        }
        if (payExpire.compareTo(Duration.ofDays(7)) > 0) {
            throw new IllegalStateException("zhichi.order.pay-expire 不得超过 7 天");
        }
        if (maxItems < 1 || maxItems > 200) {
            throw new IllegalStateException("zhichi.order.max-items 需在 1–200 之间");
        }
        if (maxQuantityPerLine < 1 || maxQuantityPerLine > 999) {
            throw new IllegalStateException("zhichi.order.max-quantity-per-line 需在 1–999 之间");
        }
    }
}
