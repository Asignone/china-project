package com.zhichi.zhichibackend.config;

import tools.jackson.databind.ObjectMapper;
import com.zhichi.zhichibackend.common.wechat.HttpWechatSessionProvider;
import com.zhichi.zhichibackend.common.wechat.MockWechatSessionProvider;
import com.zhichi.zhichibackend.common.wechat.UnavailableWechatSessionProvider;
import com.zhichi.zhichibackend.common.wechat.WechatSessionProvider;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * 微信会话通道装配（W6-2）。
 *
 * <p>判定顺序<b>不可调换</b>：先看"能不能真连上微信"，再看"是否允许 Mock"，
 * 最后才落到"不可用"。三条分支互斥，没有"两个实现同时存在"的歧义。
 *
 * <table border="1">
 *   <tr><th>条件</th><th>装配</th><th>登录行为</th></tr>
 *   <tr><td>appid + secret 齐备</td><td>{@link HttpWechatSessionProvider}</td><td>真实兑换</td></tr>
 *   <tr><td>缺凭据、mock-enabled=true</td><td>{@link MockWechatSessionProvider}</td><td>只认 {@code mock:<openid>}，响应带 {@code mock:true}</td></tr>
 *   <tr><td>其它</td><td>{@link UnavailableWechatSessionProvider}</td><td>503/50203，绝不伪造</td></tr>
 * </table>
 *
 * <p>单一环境配置体系（W8）：不再区分 dev/test/prod。是否允许 Mock 微信登录，
 * 完全由 {@code WECHAT_MOCK_ENABLED} 一个开关决定——本地开发置 true，部署到客户置 false。
 */
@Configuration
public class WechatConfig {

    private static final Logger log = LoggerFactory.getLogger(WechatConfig.class);

    @Bean
    public WechatSessionProvider wechatSessionProvider(WechatProperties properties,
                                                       ObjectMapper objectMapper) {
        if (properties.hasCredentials()) {
            log.info("微信登录通道：wechat-api（appid 已配置，长度={}）",
                    properties.getAppid().length());
            return new HttpWechatSessionProvider(properties, objectMapper);
        }
        if (properties.isMockEnabled()) {
            log.warn("微信登录通道：mock —— 只接受 mock:<openid>，不代表微信登录已接通");
            return new MockWechatSessionProvider();
        }
        log.info("微信登录通道：unavailable —— 未配置凭据且未开启 mock");
        return new UnavailableWechatSessionProvider("未配置 appid/secret，且 mock 未开启");
    }
}
