package com.zhichi.zhichibackend.common.wechat;

/**
 * 微信登录凭证兑换出口（W6-2）：把小程序 {@code wx.login()} 得到的 {@code js_code}
 * 换成 {@code openid}。
 *
 * <p><b>为什么要有这一层抽象</b>：真实实现需要 appid/secret + 外网访问，本地与隔离验收没有；
 * 若把 HTTP 调用直接写进 Service，验收只能靠"改代码注释掉真实调用"，
 * 那等于用假数据验证假逻辑。抽象之后：
 * <ul>
 *   <li>真实实现 {@link HttpWechatSessionProvider} 与生产同构；</li>
 *   <li>Mock 实现 {@link MockWechatSessionProvider} 明确标注 {@code deliversRealSession()=false}，
 *       且只在显式开启（{@code WECHAT_MOCK_ENABLED=true}，W8 下不区分环境）时装配；</li>
 *   <li>两者都不满足时装配 {@link UnavailableWechatSessionProvider}，接口返回 503/50203——
 *       <b>不会</b>退化成"凭空造一个 openid"。</li>
 * </ul>
 */
public interface WechatSessionProvider {

    /**
     * 兑换会话。
     *
     * @param jsCode 小程序 {@code wx.login()} 返回的 code
     * @return 会话（至少含 openid）
     * @throws com.zhichi.zhichibackend.common.exception.BizException
     *         {@code WECHAT_CODE_INVALID}（400/40003）或 {@code WECHAT_PROVIDER_UNAVAILABLE}（503/50203）
     */
    WechatSession code2Session(String jsCode);

    /** 通道名，仅用于日志与运维辨识（如 {@code wechat-api} / {@code mock}）。 */
    String providerName();

    /** 该通道是否真的向微信服务端兑换过凭证。Mock 恒为 false。 */
    boolean deliversRealSession();
}
