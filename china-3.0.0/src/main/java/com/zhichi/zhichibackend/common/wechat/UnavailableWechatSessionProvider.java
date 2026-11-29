package com.zhichi.zhichibackend.common.wechat;

import com.zhichi.zhichibackend.common.exception.BizException;
import com.zhichi.zhichibackend.common.exception.ErrorCode;

/**
 * 未接入微信登录时的兜底通道（W6-2）。
 *
 * <p>存在意义：让"没有 appid/secret，也不在 dev"的部署<b>照常启动</b>，但微信登录接口
 * 明确返回 {@code 503/50203}。相比"装配 Mock 顶着"，这样不会出现任何一次假的登录成功。
 */
public class UnavailableWechatSessionProvider implements WechatSessionProvider {

    private final String reason;

    public UnavailableWechatSessionProvider(String reason) {
        this.reason = reason == null ? "" : reason;
    }

    @Override
    public WechatSession code2Session(String jsCode) {
        throw new BizException(ErrorCode.WECHAT_PROVIDER_UNAVAILABLE,
                "微信登录未接入（" + reason + "）");
    }

    @Override
    public String providerName() {
        return "unavailable";
    }

    @Override
    public boolean deliversRealSession() {
        return false;
    }
}
