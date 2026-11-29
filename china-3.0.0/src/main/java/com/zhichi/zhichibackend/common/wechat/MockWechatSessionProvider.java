package com.zhichi.zhichibackend.common.wechat;

import com.zhichi.zhichibackend.common.exception.BizException;
import com.zhichi.zhichibackend.common.exception.ErrorCode;

import java.util.regex.Pattern;

/**
 * Mock 微信会话通道（W6-2，<b>仅开发/隔离验收</b>）。
 *
 * <p><b>识别规则（故意做得很窄）</b>：只接受 {@code mock:<openid>} 形式，且 openid 必须匹配
 * {@code [A-Za-z0-9_-]{6,64}}。这样：
 * <ul>
 *   <li>真实小程序传来的 code（随机 32 位串）<b>不可能</b>命中，不会出现"生产误用 Mock 也算登录成功"；</li>
 *   <li>验收脚本可以稳定地重复用同一个 openid 造/命中同一个账号，验证幂等；</li>
 *   <li>不生成随机 openid：随机会让"同一用户第二次登录变成新账号"这种缺陷被掩盖。</li>
 * </ul>
 *
 * <p><b>绝不冒充真实登录</b>：{@link #deliversRealSession()} 恒为 false，
 * {@link WechatSession#mock()} 恒为 true，响应体里带 {@code "mock": true}，
 * 验收文档与报告不得把它写成"微信登录已接通"。
 */
public class MockWechatSessionProvider implements WechatSessionProvider {

    public static final String PREFIX = "mock:";

    private static final Pattern OPENID = Pattern.compile("^[A-Za-z0-9_-]{6,64}$");

    @Override
    public WechatSession code2Session(String jsCode) {
        if (jsCode == null || !jsCode.startsWith(PREFIX)) {
            throw new BizException(ErrorCode.WECHAT_CODE_INVALID,
                    "Mock 通道只接受 mock:<openid> 形式的凭证（真实 code 需配置 WECHAT_APPID/SECRET）");
        }
        String openid = jsCode.substring(PREFIX.length()).trim();
        if (!OPENID.matcher(openid).matches()) {
            throw new BizException(ErrorCode.WECHAT_CODE_INVALID,
                    "openid 需为 6–64 位字母数字（可含 _ -）");
        }
        return new WechatSession(openid, null, true);
    }

    @Override
    public String providerName() {
        return "mock";
    }

    @Override
    public boolean deliversRealSession() {
        return false;
    }
}
