package com.zhichi.zhichibackend.common.wechat;

/**
 * 微信会话兑换结果（W6-2）。
 *
 * @param openid   用户在该小程序下的唯一标识（落库只存 HMAC，不存明文）
 * @param unionid  开放平台 unionid，可能为空
 * @param mock     是否来自 Mock 通道；<b>该标记会一路传到响应体</b>，不允许在真实通道上为 true
 */
public record WechatSession(String openid, String unionid, boolean mock) {

    public WechatSession {
        if (openid == null || openid.isBlank()) {
            throw new IllegalArgumentException("openid 不能为空");
        }
    }
}
