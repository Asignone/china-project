package com.zhichi.zhichibackend.common.wechat;

import com.zhichi.zhichibackend.common.exception.BizException;
import com.zhichi.zhichibackend.common.exception.ErrorCode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 微信会话通道的边界（W6-2）。
 *
 * <p>验证三件事，都是"真假分流"的核心：
 * <ol>
 *   <li>Mock 通道只认 {@code mock:<openid>}，真实 code 一律 40003——不存在"随便什么串都能登录"；</li>
 *   <li>Mock 永远自称 {@code deliversRealSession()=false} 且结果带 {@code mock=true}，
 *       上层与响应体据此区分，不可能被当成真实认证；</li>
 *   <li>未接入通道一律 503/50203，不返回任何会话对象。</li>
 * </ol>
 */
class WechatSessionProviderTest {

    @Test
    @DisplayName("Mock 通道：合法 mock:<openid> 返回 openid，并标注 mock=true")
    void mockAcceptsWellFormedCode() {
        MockWechatSessionProvider provider = new MockWechatSessionProvider();

        WechatSession session = provider.code2Session("mock:openid_abc123");

        assertThat(session.openid()).isEqualTo("openid_abc123");
        assertThat(session.mock()).isTrue();
        assertThat(provider.deliversRealSession()).isFalse();
        assertThat(provider.providerName()).isEqualTo("mock");
    }

    @Test
    @DisplayName("Mock 通道：真实 code / 前缀缺失 / openid 非法 → 40003")
    void mockRejectsOtherCodes() {
        MockWechatSessionProvider provider = new MockWechatSessionProvider();

        for (String code : new String[]{"0a3Xk9Zg", "mock:", "mock:ab", "mock:bad id", "mock:中文开放号"}) {
            assertThatThrownBy(() -> provider.code2Session(code))
                    .as("code=%s", code)
                    .isInstanceOf(BizException.class)
                    .extracting(e -> ((BizException) e).getErrorCode())
                    .isEqualTo(ErrorCode.WECHAT_CODE_INVALID);
        }
        assertThatThrownBy(() -> provider.code2Session(null))
                .isInstanceOf(BizException.class)
                .extracting(e -> ((BizException) e).getErrorCode())
                .isEqualTo(ErrorCode.WECHAT_CODE_INVALID);
    }

    @Test
    @DisplayName("未接入通道：任何 code 都 503/50203，不返回会话")
    void unavailableAlwaysRejects() {
        UnavailableWechatSessionProvider provider =
                new UnavailableWechatSessionProvider("生产未配置 appid/secret");

        assertThat(provider.deliversRealSession()).isFalse();
        assertThatThrownBy(() -> provider.code2Session("mock:openid_abc123"))
                .isInstanceOf(BizException.class)
                .extracting(e -> ((BizException) e).getErrorCode())
                .isEqualTo(ErrorCode.WECHAT_PROVIDER_UNAVAILABLE);
    }
}
