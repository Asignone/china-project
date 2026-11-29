package com.zhichi.zhichibackend.module.auth.service;

import com.zhichi.zhichibackend.common.audit.SecurityEventLogger;
import com.zhichi.zhichibackend.common.exception.BizException;
import com.zhichi.zhichibackend.common.exception.ErrorCode;
import com.zhichi.zhichibackend.common.security.PhoneCipher;
import com.zhichi.zhichibackend.common.security.PhoneHasher;
import com.zhichi.zhichibackend.common.security.PhoneNormalizer;
import com.zhichi.zhichibackend.module.auth.mapper.AuthIdentityMapper;
import com.zhichi.zhichibackend.module.auth.mapper.AuthUserMapper;
import com.zhichi.zhichibackend.module.auth.store.VerificationCodeStore;
import com.zhichi.zhichibackend.module.auth.vo.BindPhoneVO;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;

import java.util.Map;
import java.util.Set;

/**
 * 绑定手机号（W6-2，{@code POST /auth/bind-phone}）。
 *
 * <p><b>只做"追加登录标识"，不做"合并账号"</b>：把当前登录账号与一个手机号关联，
 * 此后该号码可用手机号登录进入本账号。号码若已属于别的账号，一律
 * {@code 409/40901}——<b>绝不</b>把两个账号的数据合并或把手机号"抢"过来。
 *
 * <p><b>为什么复用 LOGIN 场景的验证码</b>：本批不新增发码路由（契约冻结的 9 条写里
 * 没有 {@code /auth/bind-phone/sms-code}），因此校验的是通过既有
 * {@code POST /auth/sms-code} 签发的验证码。风险分析：
 * 验证码本身就是"持有该号码"的证明，登录与绑定对证明强度的要求相同；
 * 攻击者拿到别人号码的验证码，最多能把该号码绑定到自己账号上——而这需要先控制该号码，
 * 等价于已经能直接登录该号码对应的账号。**前置条件：该号码尚未注册**（已注册则被唯一键拒绝），
 * 因此不构成对既有账号的接管。若后续要支持"换绑/解绑"，必须另立场景码（{@code sms.bind}）
 * 并单独评审，不在本批偷偷扩大。
 *
 * <p><b>幂等</b>：同一号码重复绑定返回 {@code bound:true, changed:false}，不重复写库。
 * <b>并发</b>：两个请求绑定不同号码时，第一条写入后第二条命中 {@code selectIdentityId}
 * 或唯一键冲突，只会有一条成功。
 */
@Service
public class BindPhoneService {

    private static final Logger log = LoggerFactory.getLogger(BindPhoneService.class);

    private static final Set<String> ALLOWED_KEYS = Set.of("phone", "code");

    private final VerificationCodeStore codeStore;
    private final PhoneHasher phoneHasher;
    private final PhoneCipher phoneCipher;
    private final AuthUserMapper userMapper;
    private final AuthIdentityMapper identityMapper;
    private final SecurityEventLogger securityEvents;

    public BindPhoneService(VerificationCodeStore codeStore,
                            PhoneHasher phoneHasher,
                            PhoneCipher phoneCipher,
                            AuthUserMapper userMapper,
                            AuthIdentityMapper identityMapper,
                            SecurityEventLogger securityEvents) {
        this.codeStore = codeStore;
        this.phoneHasher = phoneHasher;
        this.phoneCipher = phoneCipher;
        this.userMapper = userMapper;
        this.identityMapper = identityMapper;
        this.securityEvents = securityEvents;
    }

    public BindPhoneVO bind(long userId, Map<String, Object> body, String clientIp) {
        if (body != null) {
            for (String key : body.keySet()) {
                if (!ALLOWED_KEYS.contains(key)) {
                    throw BizException.invalidParam("不支持的字段：" + key);
                }
            }
        }

        String phone = PhoneNormalizer.normalize(body == null ? null : text(body.get("phone")));
        if (phone == null) {
            throw BizException.invalidParam("手机号格式不正确");
        }
        String code = text(body.get("code"));
        if (code == null || !code.matches("\\d{6}")) {
            throw BizException.invalidParam("请输入 6 位验证码");
        }

        String hash = phoneHasher.hash(phone);

        // 1. 已绑定判断：同号幂等，异号拒绝（换绑不在本批范围）
        Long boundIdentityId = identityMapper.selectIdentityId(userId, "phone");
        if (boundIdentityId != null) {
            AuthUserMapper.IdentityAccountRow row = userMapper.selectByUserId(userId);
            String boundPhone = row == null ? "" : phoneCipher.decrypt(row.getEncryptedValue());
            if (boundPhone != null && boundPhone.equals(phone)) {
                BindPhoneVO same = new BindPhoneVO();
                same.setBound(true);
                same.setPhoneMask(PhoneNormalizer.mask(phone));
                same.setChanged(false);
                return same;
            }
            securityEvents.phoneBindRejected(userId, phone, clientIp, ErrorCode.CONFLICT, "already_bound");
            throw new BizException(ErrorCode.CONFLICT, "该账号已绑定其他手机号，换绑功能暂未开放");
        }

        // 2. 验证码校验（错/过期/锁定直接抛出，不落库）
        try {
            codeStore.verify(VerificationCodeStore.SCENE_LOGIN, hash, code);
        } catch (BizException e) {
            securityEvents.phoneBindRejected(userId, phone, clientIp, e.getErrorCode(), "code");
            throw e;
        }

        // 3. 写入身份。号码已被其他账号占用 → uk_provider_key 冲突 → 409
        byte[] encrypted;
        try {
            encrypted = phoneCipher.encrypt(phone);
        } catch (RuntimeException e) {
            log.warn("绑定手机号时加密失败，拒绝绑定以避免不可回显的身份行 userId={}", userId);
            throw new BizException(ErrorCode.INTERNAL_ERROR);
        }
        try {
            userMapper.insertIdentity(userId, "phone", hash, encrypted);
        } catch (DuplicateKeyException e) {
            securityEvents.phoneBindRejected(userId, phone, clientIp, ErrorCode.CONFLICT, "taken");
            throw new BizException(ErrorCode.CONFLICT, "该手机号已绑定其他账号");
        }

        securityEvents.phoneBound(userId, phone, clientIp);
        BindPhoneVO vo = new BindPhoneVO();
        vo.setBound(true);
        vo.setPhoneMask(PhoneNormalizer.mask(phone));
        vo.setChanged(true);
        return vo;
    }

    private static String text(Object value) {
        if (value == null) {
            return null;
        }
        String s = String.valueOf(value).trim();
        return s.isEmpty() ? null : s;
    }
}
