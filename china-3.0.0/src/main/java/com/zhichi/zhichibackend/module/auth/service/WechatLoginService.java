package com.zhichi.zhichibackend.module.auth.service;

import com.zhichi.zhichibackend.common.audit.SecurityEventLogger;
import com.zhichi.zhichibackend.common.exception.BizException;
import com.zhichi.zhichibackend.common.exception.ErrorCode;
import com.zhichi.zhichibackend.common.security.WechatOpenidHasher;
import com.zhichi.zhichibackend.common.wechat.WechatSession;
import com.zhichi.zhichibackend.common.wechat.WechatSessionProvider;
import com.zhichi.zhichibackend.module.auth.mapper.AuthIdentityMapper;
import com.zhichi.zhichibackend.module.auth.mapper.AuthUserMapper;
import com.zhichi.zhichibackend.module.auth.vo.LoginVO;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;

import java.util.Map;
import java.util.Set;

/**
 * 微信小程序登录（W6-2，{@code POST /auth/login/wechat}）。
 *
 * <p><b>幂等语义</b>：同一 openid 任何时候都命中同一个账号。
 * 新 openid 建号，老 openid 直接登录——两者都返回同一形状的 {@link LoginVO}，
 * 前端不需要区分（{@code isNew} 仅用于引导语）。
 *
 * <p><b>并发</b>：同一 openid 的两个并发请求都可能判定"账号不存在"，
 * 由 {@code uk_provider_key(provider, identity_key_hash)} 仲裁，败者回滚后重查一次
 * （与手机号注册同一套做法，不新增机制）。
 *
 * <p><b>is_test 的取值</b>：Mock 通道建 {@code is_test=1}（测试号），真实通道建 {@code is_test=0}。
 * 这与手机号登录的分流口径一致——Mock 通道不产生"正式用户"，
 * 否则本地验收造出来的账号会进入正式统计与 C 端可见性判断。
 *
 * <p><b>不写手机号</b>：微信登录不碰 {@code user_identity(provider='phone')}；
 * 绑定手机号是独立动作（{@link BindPhoneService}），两者互不代劳。
 */
@Service
public class WechatLoginService {

    private static final Logger log = LoggerFactory.getLogger(WechatLoginService.class);

    /** 允许的请求字段：其余一律 400（与 AddressInput 同一口径，不静默忽略）。 */
    private static final Set<String> ALLOWED_KEYS = Set.of("code", "nickname", "avatar_url");

    private static final int CODE_MAX = 128;
    private static final int NICKNAME_MAX = 64;
    private static final int AVATAR_MAX = 512;

    private final WechatSessionProvider provider;
    private final WechatOpenidHasher openidHasher;
    private final AuthIdentityMapper identityMapper;
    private final AccountRegistrar accountRegistrar;
    private final AuthService authService;
    private final SecurityEventLogger securityEvents;

    public WechatLoginService(WechatSessionProvider provider,
                              WechatOpenidHasher openidHasher,
                              AuthIdentityMapper identityMapper,
                              AccountRegistrar accountRegistrar,
                              AuthService authService,
                              SecurityEventLogger securityEvents) {
        this.provider = provider;
        this.openidHasher = openidHasher;
        this.identityMapper = identityMapper;
        this.accountRegistrar = accountRegistrar;
        this.authService = authService;
        this.securityEvents = securityEvents;
    }

    public LoginVO login(Map<String, Object> body, String clientIp) {
        if (body != null) {
            for (String key : body.keySet()) {
                if (!ALLOWED_KEYS.contains(key)) {
                    throw BizException.invalidParam("不支持的字段：" + key);
                }
            }
        }

        String code = text(body, "code", CODE_MAX);
        if (code == null) {
            throw BizException.invalidParam("缺少微信登录凭证 code");
        }
        String nickname = text(body, "nickname", NICKNAME_MAX);
        String avatarUrl = text(body, "avatar_url", AVATAR_MAX);

        WechatSession session;
        try {
            session = provider.code2Session(code);
        } catch (BizException e) {
            securityEvents.wechatLoginRejected(clientIp, e.getErrorCode(), "provider");
            throw e;
        }

        String hash = openidHasher.hash(session.openid());

        boolean isNew = false;
        AuthUserMapper.IdentityAccountRow account;
        try {
            account = findAccount(hash);
            if (account == null) {
                account = register(hash, session.mock(), nickname, avatarUrl);
                isNew = true;
            } else {
                authService.assertAccountUsable(account, false);
                // 昵称/头像只用于建号：已存在账号的资料以用户自己设置过的为准，
                // 不能被每次登录携带的微信资料覆盖（否则用户改过的昵称会被静默回滚）
            }
        } catch (BizException e) {
            securityEvents.wechatLoginRejected(clientIp, e.getErrorCode(), "admission");
            throw e;
        }

        LoginVO vo = authService.issueLogin(account, "", isNew,
                session.mock() ? "wechat_mock" : "wechat", clientIp);
        securityEvents.wechatLoginSucceeded(account.getUserId(), clientIp, isNew, session.mock());
        if (session.mock()) {
            log.warn("微信登录走的是 Mock 通道（不代表真实微信认证）userId={}", account.getUserId());
        }
        return vo;
    }

    /** 按 openid 摘要查账号，并转成与登录链路同构的行对象。 */
    private AuthUserMapper.IdentityAccountRow findAccount(String hash) {
        AuthIdentityMapper.WechatAccountRow row = identityMapper.selectByWechatHash(hash);
        if (row == null) {
            return null;
        }
        AuthUserMapper.IdentityAccountRow account = new AuthUserMapper.IdentityAccountRow();
        account.setUserId(row.getUserId());
        account.setUserNo(row.getUserNo());
        account.setNickname(row.getNickname());
        account.setAvatarUrl(row.getAvatarUrl());
        account.setStatus(row.getStatus());
        account.setIsTest(row.getIsTest());
        account.setDeletedAt(row.getDeletedAt());
        return account;
    }

    private AuthUserMapper.IdentityAccountRow register(String hash, boolean mock, String nickname,
                                                       String avatarUrl) {
        try {
            AccountRegistrar.RegisteredAccount created =
                    accountRegistrar.create("wechat", hash, null, mock, nickname);
            AuthUserMapper.IdentityAccountRow row = new AuthUserMapper.IdentityAccountRow();
            row.setUserId(created.userId());
            row.setUserNo(created.userNo());
            row.setNickname(nickname == null || nickname.isBlank() ? "执瓷用户" : nickname);
            row.setAvatarUrl(avatarUrl == null ? "" : avatarUrl);
            row.setStatus("active");
            row.setIsTest(mock);
            return row;
        } catch (DuplicateKeyException e) {
            // 并发建号：对手已插入同一 openid，回查即可（败者不产生第二个账号）
            AuthUserMapper.IdentityAccountRow existing = findAccount(hash);
            if (existing == null) {
                throw e;
            }
            log.info("微信并发建号冲突，改用已存在账号 userId={}", existing.getUserId());
            authService.assertAccountUsable(existing, false);
            return existing;
        }
    }

    private static String text(Map<String, Object> body, String key, int max) {
        if (body == null) {
            return null;
        }
        Object value = body.get(key);
        if (value == null) {
            return null;
        }
        String s = String.valueOf(value).trim();
        if (s.isEmpty()) {
            return null;
        }
        if (s.length() > max) {
            throw new BizException(ErrorCode.INVALID_PARAM, key + " 超过长度上限 " + max);
        }
        return s;
    }
}
