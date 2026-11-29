package com.zhichi.zhichibackend.config;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * 内容可见性配置（{@code zhichi.content.*}）。对应技术方案 V2.1.1 §6.1 / §13.1。
 *
 * <p>仅第 12 项配置：控制是否允许直接访问测试店铺/测试商品。
 * 单一环境配置体系（W8）：是否允许由 {@code CONTENT_ALLOW_TEST_DIRECT_ACCESS} 开关决定，
 * 不区分 dev/test/prod；本地开发置 true，部署到客户置 false。
 * 真正的取值消费在 T07 的隔离改造里，本阶段只做绑定与校验。
 */
@Getter
@Setter
@Component
@ConfigurationProperties(prefix = "zhichi.content")
public class ContentProperties {

    /** 是否允许通过 id/溯源码直接访问 is_test=1 的数据。 */
    private boolean allowTestDirectAccess = false;
}
