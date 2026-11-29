package com.zhichi.zhichibackend.common.auth;

import com.zhichi.zhichibackend.common.audit.AdminOperationLogger;
import com.zhichi.zhichibackend.common.audit.SecurityEventLogger;
import com.zhichi.zhichibackend.common.exception.BizException;
import com.zhichi.zhichibackend.common.exception.ErrorCode;
import com.zhichi.zhichibackend.common.security.PhoneCipher;
import com.zhichi.zhichibackend.common.security.PhoneHasher;
import com.zhichi.zhichibackend.common.security.PhoneNormalizer;
import com.zhichi.zhichibackend.common.sms.SmsCodeService;
import com.zhichi.zhichibackend.common.sms.SmsScene;
import com.zhichi.zhichibackend.config.AuthProperties;
import com.zhichi.zhichibackend.module.auth.mapper.AdminStepUpMapper;
import com.zhichi.zhichibackend.module.auth.mapper.AuthUserMapper;
import com.zhichi.zhichibackend.module.auth.store.VerificationCodeStore;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 管理员二次验证（step-up）服务（T0-6）。
 *
 * <p><b>不能替代 JWT 主身份认证</b>：step-up 只是"在已登录前提下，再验一次管理员本人"，
 * 所有请求仍需携带有效 JWT；本服务只产出/校验一条附加会话记录。
 *
 * <p>会话绑定 {@code (user_id, jti)}：{@code jti} 来自当前 JWT，因此换 token（重新登录）即换会话，
 * 旧 step-up 自动不匹配（S-07）。有效期默认 30m（{@link AuthProperties.AdminStepUp#getTtl()}）。
 *
 * <p>手机号<b>只从服务端取</b>：{@code sendCode} 按 {@code userId} 回查 {@code user_identity} 解密，
 * <b>绝不</b>读请求体里的任何 phone 字段（G7 判据、S-08）。
 *
 * <p>验证码不落明文：{@link VerificationCodeStore} 内部只存 SHA-256；日志只打掩码。
 */
@Service
public class AdminStepUpService {

    private static final Logger log = LoggerFactory.getLogger(AdminStepUpService.class);

    /** 与登录码同规则：6 位数字。 */
    private static final String CODE_PATTERN = "\\d{6}";

    private final AdminStepUpMapper stepUpMapper;
    private final AuthUserMapper userMapper;
    private final VerificationCodeStore codeStore;
    private final PhoneHasher phoneHasher;
    private final PhoneCipher phoneCipher;
    private final AdminOperationLogger auditLogger;
    private final AuthProperties authProperties;
    private final Identity identity;
    private final SmsCodeService smsCodeService;
    private final SecurityEventLogger securityEvents;

    public AdminStepUpService(AdminStepUpMapper stepUpMapper,
                              AuthUserMapper userMapper,
                              VerificationCodeStore codeStore,
                              PhoneHasher phoneHasher,
                              PhoneCipher phoneCipher,
                              AdminOperationLogger auditLogger,
                              AuthProperties authProperties,
                              Identity identity,
                              SmsCodeService smsCodeService,
                              SecurityEventLogger securityEvents) {
        this.stepUpMapper = stepUpMapper;
        this.userMapper = userMapper;
        this.codeStore = codeStore;
        this.phoneHasher = phoneHasher;
        this.phoneCipher = phoneCipher;
        this.auditLogger = auditLogger;
        this.authProperties = authProperties;
        this.identity = identity;
        this.smsCodeService = smsCodeService;
        this.securityEvents = securityEvents;
    }

    /**
     * 发码：服务端取当前账号绑定手机，向 {@code admin_step_up} 场景签发。
     *
     * <p>请求体被<b>完全忽略</b>（方法不接收 body），这是 S-08/G7 的关键。
     *
     * <p>W5 Stage 1：不再有"生产直接 501"的分支——非开发固定码时走 {@link SmsCodeService}
     * （本轮为 Mock 通道）。发送失败会抛 502/50201，并作废刚写入的验证码。
     *
     * @return 验证码有效期秒数
     */
    public int sendCode(String clientIp) {
        long userId = identity.id();
        requireAdmin(userId);
        String phone = requireBoundPhone(userId);

        // 开发固定码：配置非空、且手机在白名单时生效；否则走短信通道
        String devCode = resolveDevFixedCodeOrNull(phone);
        smsCodeService.issue(SmsScene.ADMIN_STEP_UP, phone, clientIp, devCode);

        log.info("管理员 step-up 发码 userId={} phoneMask={} ip={} channel={}",
                userId, PhoneNormalizer.mask(phone), clientIp, devCode == null ? "sms" : "dev_fixed");
        return 300;
    }

    /**
     * 校验验证码并写 step-up 会话（与审计同事务）。
     *
     * @param code      6 位验证码（请求体里唯一的字段，<b>不接收手机号</b>）
     * @param clientIp  请求方 IP，写入会话记录
     * @param userAgent User-Agent，写入会话记录（截断 255）
     * @return 到期时间
     */
    @Transactional
    public LocalDateTime verify(String code, String clientIp, String userAgent) {
        long userId = identity.id();
        requireAdmin(userId);
        String jti = identity.jti();
        if (code == null || !code.matches(CODE_PATTERN)) {
            throw BizException.invalidParam("请输入 6 位验证码");
        }
        String phone = requireBoundPhone(userId);

        // 校验并消费（场景隔离：登录码不能用于 step-up，反之亦然）
        try {
            codeStore.verify(VerificationCodeStore.SCENE_ADMIN_STEP_UP, phoneHasher.hash(phone), code);
        } catch (BizException e) {
            securityEvents.verifyFailed(SmsScene.ADMIN_STEP_UP, userId, phone, clientIp, e.getErrorCode());
            throw e;
        }
        securityEvents.verifySucceeded(SmsScene.ADMIN_STEP_UP, userId, phone, clientIp);

        LocalDateTime expiresAt = LocalDateTime.now().plus(authProperties.getAdminStepUp().getTtl());

        AdminStepUpMapper.AdminStepUpRow row = new AdminStepUpMapper.AdminStepUpRow();
        row.setUserId(userId);
        row.setJti(jti);
        row.setExpiresAt(expiresAt);
        row.setIp(clientIp == null ? "" : clientIp);
        row.setUa(truncateUa(userAgent));
        // 同 (user_id, jti) 已存在时复位（不新增行）——G7「同一 (user_id, jti) 只有 1 行」
        stepUpMapper.insert(row);

        Map<String, Object> after = new LinkedHashMap<>();
        after.put("userId", userId);
        after.put("jti", jti);
        after.put("expiresAt", expiresAt.toString());
        auditLogger.logRequired("admin.step_up", "admin_step_up_session", String.valueOf(userId), null, after);

        log.info("管理员 step-up 验证通过 userId={} jti={} expiresAt={}", userId, jti, expiresAt);
        return expiresAt;
    }

    /**
     * 查询当前管理员是否已通过 step-up（前端进门判断）。
     *
     * @return 有效会话；无则 null
     */
    public AdminStepUpMapper.AdminStepUpRow currentSession() {
        long userId = identity.id();
        String jti = identity.jti();
        return stepUpMapper.selectValid(userId, jti);
    }

    /**
     * 主动退出管理员态：撤销当前 jti 的会话（与审计同事务）。
     */
    @Transactional
    public boolean revoke() {
        long userId = identity.id();
        String jti = identity.jti();
        int affected = stepUpMapper.revokeByUserAndJti(userId, jti, "logout");
        if (affected > 0) {
            Map<String, Object> after = new LinkedHashMap<>();
            after.put("userId", userId);
            after.put("jti", jti);
            after.put("reason", "logout");
            auditLogger.logRequired("admin.step_up.revoke", "admin_step_up_session",
                    String.valueOf(userId), null, after);
        }
        log.info("管理员 step-up 撤销 userId={} jti={} affected={}", userId, jti, affected);
        return true;
    }

    /** 是否强制 step-up（{@code required=false} 时拦截器放行，仅 dev 允许）。 */
    public boolean required() {
        return authProperties.getAdminStepUp().isRequired();
    }

    /**
     * 供 {@code GET /auth/session} 计算 {@code admin_verified}：**服务端实时状态**，
     * 不接受客户端传入的任何标记。
     *
     * @param jti 当前凭证标识；为空一律 false（没有 jti 就不可能有绑定会话）
     */
    public boolean verifiedFor(long userId, String jti) {
        if (userId <= 0 || jti == null || jti.isBlank()) {
            return false;
        }
        return stepUpMapper.selectValid(userId, jti) != null;
    }

    // ---------------------------------------------------------------- 内部

    /**
     * 角色门（服务层第二道）：即便 Security 的 matcher 已要求 ADMIN，
     * 这里再按 <b>库中实时角色</b>判一次——token 里的 {@code rol} 是登录时的快照，
     * 角色被撤销后到 token 过期前仍有最长 2h 的空窗，step-up 这种提权动作不能吃这个空窗。
     */
    private void requireAdmin(long userId) {
        List<String> roles = userMapper.selectRoles(userId);
        if (roles == null || !roles.contains("admin")) {
            throw new BizException(ErrorCode.FORBIDDEN);
        }
    }

    private static String truncateUa(String userAgent) {
        if (userAgent == null) {
            return "";
        }
        return userAgent.length() > 255 ? userAgent.substring(0, 255) : userAgent;
    }

    /** 取当前账号绑定手机；未绑定 → 403，message 明确（不得回退口令）。 */
    private String requireBoundPhone(long userId) {
        AuthUserMapper.IdentityAccountRow account = userMapper.selectByUserId(userId);
        if (account == null) {
            throw new BizException(ErrorCode.ACCOUNT_DISABLED);
        }
        byte[] encrypted = account.getEncryptedValue();
        if (encrypted == null || encrypted.length == 0) {
            throw new BizException(ErrorCode.FORBIDDEN, "当前账号未绑定手机号，无法进行二次验证");
        }
        String phone = phoneCipher.decrypt(encrypted);
        if (phone == null || !PhoneNormalizer.isValid(phone)) {
            throw new BizException(ErrorCode.FORBIDDEN, "当前账号未绑定手机号，无法进行二次验证");
        }
        return phone;
    }

    /**
     * 解析本次应使用的开发固定码：配置非空、且手机在白名单时返回该码，否则返回 {@code null}。
     *
     * <p>{@code null} 表示"走短信通道"（W5 Stage 1 起由 {@link SmsCodeService} 下发）。
     *
     * <p>单一环境配置体系（W8）：不再区分 prod。是否用开发固定码，只看
     * {@code DEV_STEP_UP_CODE} 是否配置——本地开发配置它，部署到客户时置空即走短信通道。
     *
     * <p>白名单外的号码在配置了 dev-code 时<b>仍然报错</b>（不静默降级到短信）：
     * 否则"开发码只对白名单生效"这条约束会被悄悄绕开，测试时无法察觉配置已退化。
     */
    private String resolveDevFixedCodeOrNull(String phone) {
        String devCode = authProperties.getAdminStepUp().getDevCode();
        boolean hasDevCode = devCode != null && !devCode.isBlank();

        if (!hasDevCode) {
            return null;
        }
        List<String> whitelist = authProperties.getDevLogin().whitelistItems();
        boolean allowed = whitelist.stream()
                .map(PhoneNormalizer::normalize)
                .filter(java.util.Objects::nonNull)
                .anyMatch(phone::equals);
        if (!allowed) {
            // dev 码只对白名单手机生效；非白名单一律按"验证码不可用"处理
            throw new BizException(ErrorCode.CODE_WRONG, "该账号不在开发验证码白名单内");
        }
        return devCode;
    }
}
