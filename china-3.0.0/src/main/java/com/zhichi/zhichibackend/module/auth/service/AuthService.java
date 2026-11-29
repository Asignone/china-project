package com.zhichi.zhichibackend.module.auth.service;

import com.zhichi.zhichibackend.common.constant.ShopLevels;
import com.zhichi.zhichibackend.common.audit.SecurityEventLogger;
import com.zhichi.zhichibackend.common.exception.BizException;
import com.zhichi.zhichibackend.common.exception.ErrorCode;
import com.zhichi.zhichibackend.common.security.PhoneCipher;
import com.zhichi.zhichibackend.common.security.PhoneHasher;
import com.zhichi.zhichibackend.common.security.PhoneNormalizer;
import com.zhichi.zhichibackend.common.auth.AdminStepUpService;
import com.zhichi.zhichibackend.common.auth.JwtIssuer;
import com.zhichi.zhichibackend.common.sms.SmsCodeService;
import com.zhichi.zhichibackend.common.sms.SmsScene;
import com.zhichi.zhichibackend.module.auth.dto.LoginRequest;
import com.zhichi.zhichibackend.module.auth.dto.SmsCodeRequest;
import com.zhichi.zhichibackend.module.auth.mapper.AuthUserMapper;
import com.zhichi.zhichibackend.module.auth.store.VerificationCodeStore;
import com.zhichi.zhichibackend.module.auth.vo.LoginVO;
import com.zhichi.zhichibackend.module.auth.vo.SessionVO;
import com.zhichi.zhichibackend.module.auth.vo.SmsCodeVO;
import com.zhichi.zhichibackend.module.auth.vo.UserVM;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;

import java.util.List;

/**
 * 手机号验证码登录（技术方案 V2.1.1 §5 / §7 / §8 / §11）。
 *
 * <p><b>W5 Stage 1 起有两条通道</b>，判定顺序固定：
 * <pre>
 * A. 开发固定码通道（DEV_LOGIN_ENABLED=true 时）
 *    ① 白名单 → 40303   ② 固定码   ③ 只允许 is_test=1 账号（真实账号 40304）
 * B. 短信通道（DEV_LOGIN_ENABLED=false 时）
 *    ① 随机码 + 通道下发 → 失败 50201   ② 允许 is_test=0/1   ③ 新号建为 is_test=0
 * 共同：手机号规范化 → 40001；验证码校验 → 40002/40004/40005；账号状态 → 40105
 * </pre>
 *
 * <p><b>为什么准入要分通道而不是删掉 is_test 判断</b>：
 * {@code is_test=1} 是本项目隔离"开发/测试数据"与"真实数据"的<b>唯一</b>标记——
 * C 端查询（{@code ProductQueryMapper} 等处）硬过滤 {@code s.is_test=0}，
 * JWT 的 {@code tst} claim 也来自它。开发固定码能进真实账号 = 任何人都能用固定码登录真实用户；
 * 客户部署建出的账号若被打上 is_test=1 = 用户永远看不到自己的店铺与作品。
 * 因此两条通道的准入必须相反：开发通道只进测试号，短信通道必须建正式号。
 *
 * <p>单一环境配置体系（W8）：不再区分 dev/test/prod。固定码通道是否启用，
 * 由 {@code DEV_LOGIN_ENABLED} 一个开关决定——本地开发置 true，部署到客户置 false。
 *
 * <p>安全约束（延续既有）：
 * <ul>
 *   <li>请求体里的任何角色字段都不读取（{@link LoginRequest} 只声明 phone/code）；</li>
 *   <li>日志不出现明文手机号、验证码、token（见 {@link SecurityEventLogger}）；</li>
 *   <li>验证码回显 {@code devCode} 仅在通道未真实送达时出现。</li>
 * </ul>
 */
@Service
public class AuthService {

    private static final Logger log = LoggerFactory.getLogger(AuthService.class);

    /** 方案 §7.1：验证码固定 300s */
    private static final int CODE_TTL_SECONDS = 300;

    private final DevLoginGuard devLoginGuard;
    private final VerificationCodeStore codeStore;
    private final PhoneHasher phoneHasher;
    private final PhoneCipher phoneCipher;
    private final AuthUserMapper userMapper;
    private final AccountRegistrar accountRegistrar;
    private final JwtIssuer jwtIssuer;
    private final AdminStepUpService adminStepUpService;
    private final SmsCodeService smsCodeService;
    private final SecurityEventLogger securityEvents;

    public AuthService(DevLoginGuard devLoginGuard,
                       VerificationCodeStore codeStore,
                       PhoneHasher phoneHasher,
                       PhoneCipher phoneCipher,
                       AuthUserMapper userMapper,
                       AccountRegistrar accountRegistrar,
                       JwtIssuer jwtIssuer,
                       AdminStepUpService adminStepUpService,
                       SmsCodeService smsCodeService,
                       SecurityEventLogger securityEvents) {
        this.devLoginGuard = devLoginGuard;
        this.codeStore = codeStore;
        this.phoneHasher = phoneHasher;
        this.phoneCipher = phoneCipher;
        this.userMapper = userMapper;
        this.accountRegistrar = accountRegistrar;
        this.jwtIssuer = jwtIssuer;
        this.adminStepUpService = adminStepUpService;
        this.smsCodeService = smsCodeService;
        this.securityEvents = securityEvents;
    }

    /**
     * 申请登录验证码。
     *
     * <p>开发固定码通道：不走通道、直接回显固定码（仅白名单）。
     * 短信通道：随机码 + 下发；失败返回 502/50201，绝不静默成功。
     */
    public SmsCodeVO sendCode(SmsCodeRequest request, String clientIp) {
        String phone = requirePhone(request == null ? null : request.phone());

        String devFixedCode = null;
        if (devLoginGuard.fixedCodeEnabled()) {
            devLoginGuard.ensureAllowed(phone);
            devFixedCode = devLoginGuard.fixedCode();
        }

        SmsCodeService.Issued issued = smsCodeService.issue(SmsScene.LOGIN, phone, clientIp, devFixedCode);

        SmsCodeVO vo = new SmsCodeVO();
        vo.setTtl(CODE_TTL_SECONDS);
        // 只有非 prod 且未真实送达时才回显；生产永远不出现该字段
        if (issued.echoableForDev()) {
            vo.setDevCode(issued.code());
        }
        log.info("签发登录验证码 phoneMask={} ip={} channel={}",
                PhoneNormalizer.mask(phone), clientIp, devFixedCode == null ? "sms" : "dev_fixed");
        return vo;
    }

    /**
     * 手机号 + 验证码登录。
     *
     * <p>按通道决定准入：开发固定码只进测试号；短信通道允许正式号并建正式号。
     */
    public LoginVO login(LoginRequest request, String clientIp) {
        String phone = requirePhone(request == null ? null : request.phone());
        boolean devFixed = devLoginGuard.fixedCodeEnabled();
        if (devFixed) {
            devLoginGuard.ensureAllowed(phone);
        }

        String code = request == null ? null : request.code();
        if (code == null || !code.matches("\\d{6}")) {
            throw BizException.invalidParam("请输入 6 位验证码");
        }

        String hash = phoneHasher.hash(phone);
        try {
            codeStore.verify(VerificationCodeStore.SCENE_LOGIN, hash, code);
        } catch (BizException e) {
            securityEvents.verifyFailed(SmsScene.LOGIN, null, phone, clientIp, e.getErrorCode());
            throw e;
        }

        boolean isNew = false;
        AuthUserMapper.IdentityAccountRow account;
        try {
            account = userMapper.selectByPhoneHash(hash);
            if (account == null) {
                // 开发固定码通道建测试号（isTest=true），短信通道建正式号（isTest=false）
                account = register(hash, phone, devFixed);
                isNew = true;
            } else {
                assertUsable(account, devFixed);
            }
        } catch (BizException e) {
            securityEvents.loginRejected(phone, clientIp, e.getErrorCode(), "admission");
            throw e;
        }

        userMapper.updateLastLogin(account.getUserId());

        securityEvents.verifySucceeded(SmsScene.LOGIN, account.getUserId(), phone, clientIp);
        securityEvents.loginSucceeded(account.getUserId(), phone, clientIp, isNew, !devFixed);
        return issueLogin(account, phone, isNew, devFixed ? "dev_fixed" : "sms", clientIp);
    }

    /**
     * 签发登录凭证并组装用户视图（W6-2 抽出的公共尾段，手机号登录与微信登录共用）。
     *
     * <p><b>为什么抽出来</b>：token 的 {@code rol}/{@code tst} claim、UserVM 的
     * 店主/等级/城市回填、{@code admin_verified} 的取值口径，三处逻辑只要有一处走岔，
     * 就会出现"微信登录进来的用户看不到自己的店"这类只在特定通道复现的缺陷。
     * 因此两条通道必须走同一段代码，只在"准入判定"与"安全事件"上分开。
     *
     * <p>本方法<b>不做</b>准入判定（账号禁用 / 测试号限制），调用方必须在调用前完成。
     *
     * @param phone 已规范化的手机号；微信通道无手机号时传空串（仅用于掩码展示）
     * @param channel 通道名，仅用于日志：{@code dev_fixed} / {@code sms} / {@code wechat} / {@code wechat_mock}
     */
    public LoginVO issueLogin(AuthUserMapper.IdentityAccountRow account, String phone, boolean isNew,
                              String channel, String clientIp) {
        List<String> roles = userMapper.selectRoles(account.getUserId());
        UserVM user = buildUser(account, phone, roles);

        LoginVO vo = new LoginVO();
        vo.setToken(jwtIssuer.issue(account.getUserId(), account.getUserNo(), roles,
                Boolean.TRUE.equals(account.getIsTest())));
        vo.setTokenType("Bearer");
        vo.setExpiresIn(jwtIssuer.expiresInSeconds());
        vo.setIsNew(isNew);
        vo.setUser(user);
        vo.setAccount(user);

        log.info("登录成功 userId={} userNo={} roles={} isNew={} isTest={} channel={} ip={}",
                account.getUserId(), account.getUserNo(), roles, isNew, account.getIsTest(),
                channel, clientIp);
        return vo;
    }

    /**
     * 准入的"账号状态"部分（与登录通道无关，W6-2 起供微信通道复用）。
     *
     * <p>两条判定顺序固定：软删 → 非 active。
     * 通道相关的那条（开发固定码只进测试号，40304）留在 {@link #assertUsable} 里，
     * 因为微信通道没有"开发固定码"这个概念。
     *
     * <p>单一环境配置体系（W8）：不再有"生产环境测试号"这条拦截——测试号隔离完全由
     * 固定码通道的 {@link #assertUsable} 承担，短信/微信通道统一建正式号。
     */
    public void assertAccountUsable(AuthUserMapper.IdentityAccountRow row, boolean devFixedChannel) {
        if (row.getDeletedAt() != null) {
            throw new BizException(ErrorCode.ACCOUNT_DISABLED);
        }
        if (!"active".equalsIgnoreCase(row.getStatus())) {
            throw new BizException(ErrorCode.ACCOUNT_DISABLED);
        }
    }

    /**
     * 会话恢复（技术方案 V2.1.1 §9.4 / T12）。
     *
     * <p>前置：调用方（Controller）已确认当前身份是 {@code JwtAuthenticationToken}，
     * {@code userId} 与 {@code jti} 均来自已验签的凭证，<b>绝不</b>来自请求参数。
     * 这里按主键回读账号 + 身份密文，解密出手机号用于掩码，与登录返回的 UserVM 同构。
     *
     * <p>T0-6：{@code admin_verified} 为<b>服务端实时计算</b>——
     * 只有「当前账号在库中仍是 admin」且「当前 {@code (userId, jti)} 存在未过期未撤销的
     * step-up 会话」时才为 true。客户端传来的任何标记一律不读。
     *
     * <p>账号已不存在时抛 {@link ErrorCode#ACCOUNT_DISABLED}（token 合法但账号已删），
     * 而不是静默返回空对象；正常情况下过滤器已拦下禁用/注销，这里兜底 fail-closed。
     */
    public SessionVO session(long userId, String jti) {
        AuthUserMapper.IdentityAccountRow account = userMapper.selectByUserId(userId);
        if (account == null) {
            throw new BizException(ErrorCode.ACCOUNT_DISABLED);
        }
        if (account.getDeletedAt() != null || !"active".equalsIgnoreCase(account.getStatus())) {
            throw new BizException(ErrorCode.ACCOUNT_DISABLED);
        }

        String phone = phoneCipher.decrypt(account.getEncryptedValue());
        List<String> roles = userMapper.selectRoles(userId);
        UserVM user = buildUser(account, phone, roles);

        SessionVO vo = new SessionVO();
        vo.setAccount(user);
        // 非 admin 恒 false：避免"顾客的某个 jti 被写入过 step-up 记录"这种脏数据造成误解
        vo.setAdminVerified(roles.contains("admin") && adminStepUpService.verifiedFor(userId, jti));
        return vo;
    }

    // ------------------------------------------------------------------ 内部

    private String requirePhone(String raw) {
        String normalized = PhoneNormalizer.normalize(raw);
        if (normalized == null) {
            throw BizException.invalidParam("手机号格式不正确");
        }
        return normalized;
    }

    /**
     * 命中已存在账号时的准入判定。
     *
     * <p>三条规则，顺序不可换（换序会给出错误的错误码）：
     * <ol>
     *   <li><b>开发固定码通道</b>：{@code is_test=0} 的正式账号一律 40304。
     *       这是"开发后门不得触达真实用户"的最后一道闸，绝不放宽；</li>
     *   <li>账号已软删 / 非 active → 40105（任何通道一致）；</li>
     *   <li><b>生产 + 测试号</b>：拒绝登录。生产库里出现 {@code is_test=1} 只可能是
     *       误导入的夹具数据，放它进来会让"测试店铺不进公共展示"的隔离失效。</li>
     * </ol>
     *
     * @param devFixed 本次是否走开发固定码通道
     */
    private void assertUsable(AuthUserMapper.IdentityAccountRow row, boolean devFixed) {
        if (devFixed && !Boolean.TRUE.equals(row.getIsTest())) {
            // 绝不把 is_test=0 的账号改成 1，也不允许开发登录进入真实账号
            throw new BizException(ErrorCode.REAL_ACCOUNT_DENIED);
        }
        // 其余三条与通道无关，抽到 assertAccountUsable（W6-2）
        assertAccountUsable(row, devFixed);
    }

    /**
     * 建号；并发下由 uk_provider_key 仲裁，败者回滚后重查一次。
     *
     * @param isTest 开发固定码通道建测试号，短信通道建正式号（W5 Stage 1 关键分流）
     */
    private AuthUserMapper.IdentityAccountRow register(String hash, String phone, boolean isTest) {
        byte[] encrypted;
        try {
            encrypted = phoneCipher.encrypt(phone);
        } catch (RuntimeException e) {
            // 加密不是登录的必要条件（登录只依赖 HMAC），失败时留 NULL，不阻断
            log.warn("手机号加密失败，encrypted_value 留空 reason={}", e.getClass().getSimpleName());
            encrypted = null;
        }

        try {
            AccountRegistrar.RegisteredAccount created = accountRegistrar.create(hash, encrypted, isTest);
            AuthUserMapper.IdentityAccountRow row = new AuthUserMapper.IdentityAccountRow();
            row.setUserId(created.userId());
            row.setUserNo(created.userNo());
            row.setNickname("执瓷用户");
            row.setStatus("active");
            row.setIsTest(isTest);
            return row;
        } catch (DuplicateKeyException e) {
            AuthUserMapper.IdentityAccountRow existing = userMapper.selectByPhoneHash(hash);
            if (existing == null) {
                throw e;
            }
            log.info("并发建号冲突，改用已存在账号 userId={}", existing.getUserId());
            assertUsable(existing, !isTest);
            return existing;
        }
    }

    private UserVM buildUser(AuthUserMapper.IdentityAccountRow account, String phone, List<String> roles) {
        boolean isAdmin = roles.contains("admin");
        boolean isArtisan = roles.contains("artisan");

        UserVM vm = new UserVM();
        vm.setId(account.getUserId());
        vm.setUserNo(account.getUserNo());
        vm.setNickname(account.getNickname() == null ? "" : account.getNickname());
        vm.setAvatarUrl(account.getAvatarUrl() == null ? "" : account.getAvatarUrl());
        vm.setAvatarText(avatarText(vm.getNickname()));
        vm.setPhoneMask(PhoneNormalizer.mask(phone));
        vm.setRole(isAdmin ? "admin" : (isArtisan ? "artisan" : "customer"));
        vm.setRoles(roles);
        vm.setIsAdmin(isAdmin);
        vm.setIsArtisan(isArtisan);
        vm.setStatus(account.getStatus());
        vm.setIsTest(Boolean.TRUE.equals(account.getIsTest()));
        vm.setLevel("");
        vm.setLevelText("");
        vm.setArtisanName("");
        vm.setShopId(null);

        if (isArtisan) {
            AuthUserMapper.ShopRow shop = userMapper.selectShopByOwner(account.getUserId());
            if (shop != null) {
                vm.setShopId(shop.getShopNo());
                vm.setLevel(shop.getLevelCode() == null ? "" : shop.getLevelCode());
                vm.setLevelText(ShopLevels.text(shop.getLevelCode()));
                vm.setArtisanName(vm.getNickname());
                vm.setCity(shop.getCity() == null ? "" : shop.getCity());
                return vm;
            }
        }

        AuthUserMapper.ProfileRow profile = userMapper.selectProfile(account.getUserId());
        vm.setCity(profile == null || profile.getCity() == null ? "" : profile.getCity());
        return vm;
    }

    private static String avatarText(String nickname) {
        return nickname == null || nickname.isEmpty() ? "瓷" : nickname.substring(0, 1);
    }
}
