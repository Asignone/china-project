package com.zhichi.zhichibackend.module.auth.service;

import com.zhichi.zhichibackend.module.auth.mapper.AuthUserMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * 建号事务（技术方案 V2.1.1 §5.1 ⑦ / §5.2）。
 *
 * <p>五表同事务：{@code user_account → user_identity → user_role → user_profile → user_privacy_setting}。
 * 任一步失败整段回滚，不留半套账号；同号并发由 {@code uk_provider_key} 仲裁，
 * 败者回滚后由调用方重查一次。
 *
 * <p>独立事务（REQUIRES_NEW）：建号失败不应把外层（例如登录统计）一起拖垮；
 * 同时使用户编号的独立事务语义清晰。
 */
@Service
public class AccountRegistrar {

    private final AuthUserMapper userMapper;
    private final UserNoGenerator userNoGenerator;

    public AccountRegistrar(AuthUserMapper userMapper, UserNoGenerator userNoGenerator) {
        this.userMapper = userMapper;
        this.userNoGenerator = userNoGenerator;
    }

    public record RegisteredAccount(long userId, String userNo) {
    }

    /**
     * @param phoneHash      手机号 HMAC
     * @param encryptedPhone AES-GCM 密文（可为 null：加密失败不阻断建号）
     * @param isTest         是否测试账号（W5 Stage 1）：开发固定码通道 true，短信通道 false。
     *                       该值直接决定 C 端可见性与 JWT 的 {@code tst} claim，不可由调用方随意传错
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public RegisteredAccount create(String phoneHash, byte[] encryptedPhone, boolean isTest) {
        return create("phone", phoneHash, encryptedPhone, isTest, "执瓷用户");
    }

    /**
     * 按身份类型建号（W6-2 微信登录复用同一套五表事务）。
     *
     * <p><b>为什么不再复制一份"微信建号"方法</b>：五表写入顺序、角色默认值、资料/隐私初始化
     * 必须与手机号注册完全一致——两份实现早晚会漂移（漏插 user_privacy_setting 这种问题
     * 在登录侧不会立刻报错，只会让隐私开关失效）。
     *
     * @param provider    {@code phone} / {@code wechat}，写入 {@code user_identity.provider}
     * @param identityHash 对应 provider 的 HMAC 摘要（手机号或 openid）
     * @param encrypted   可解密回显的密文；openid 属不可回显信息，传 {@code null}
     * @param isTest      是否测试账号（Mock 微信通道 true；真实通道 false）
     * @param nickname    初始昵称（微信可带用户昵称，缺省"执瓷用户"）
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public RegisteredAccount create(String provider, String identityHash, byte[] encrypted,
                                    boolean isTest, String nickname) {
        String userNo = userNoGenerator.next();

        AuthUserMapper.AccountInsert row = new AuthUserMapper.AccountInsert();
        row.setUserNo(userNo);
        row.setNickname(nickname == null || nickname.isBlank() ? "执瓷用户" : nickname.trim());
        row.setStatus("active");
        row.setIsTest(isTest);
        userMapper.insertAccount(row);

        long userId = row.getId();
        userMapper.insertIdentity(userId, provider, identityHash, encrypted);
        userMapper.insertRole(userId, "customer");
        userMapper.insertProfile(userId);
        userMapper.insertPrivacySetting(userId);
        return new RegisteredAccount(userId, userNo);
    }
}
