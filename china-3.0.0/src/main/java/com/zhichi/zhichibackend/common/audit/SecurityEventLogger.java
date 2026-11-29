package com.zhichi.zhichibackend.common.audit;

import com.zhichi.zhichibackend.common.sms.SmsScene;
import com.zhichi.zhichibackend.common.exception.ErrorCode;
import com.zhichi.zhichibackend.common.security.PhoneNormalizer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * 认证安全事件留痕（W5 Stage 1）。
 *
 * <p><b>为什么不复用 {@code admin_operation_log}</b>：那张表的 {@code actor_user_id} 是
 * NOT NULL 且带外键，而登录发码发生在"身份尚未确立"的时刻（甚至可能是新用户），
 * 强行写入只能伪造 actor。因此登录侧的安全事件落在结构化日志里，
 * 管理员侧（身份已知）继续写库审计，两者通过 {@code scene} 字段对齐。
 *
 * <p><b>写入纪律</b>（与 S1-5 要求一致）：
 * <ul>
 *   <li>永不记录验证码明文，连掩码形式也不记；</li>
 *   <li>手机号只记掩码（{@code 138****0003}）；</li>
 *   <li>永不记录完整 JWT、密钥、AccessKey；</li>
 *   <li>成功与失败都记，且区分登录 / step-up 两个场景，便于按 scene 聚合告警。</li>
 * </ul>
 *
 * <p>输出为单行 {@code key=value}，可直接被日志采集器解析；logger 名固定为
 * {@code SECURITY_EVENT}，便于单独配置保留策略与告警规则。
 */
@Component
public class SecurityEventLogger {

    /** 独立 logger 名：安全事件不能和业务日志混在同一条保留策略里。 */
    private static final Logger log = LoggerFactory.getLogger("SECURITY_EVENT");

    /** 发码成功（含"走了 mock 通道"这一事实，避免把 mock 当真实送达）。 */
    public void codeSent(SmsScene scene, String phone, String ip, boolean viaSms) {
        log.info("action=sms.code.sent scene={} phoneMask={} ip={} channel={}",
                scene.code(), mask(phone), safe(ip), viaSms ? "sms" : "dev_fixed");
    }

    /** 发码失败（服务商异常 / 未配置），不写验证码。 */
    public void codeSendFailed(SmsScene scene, String phone, String ip) {
        log.warn("action=sms.code.send_failed scene={} phoneMask={} ip={}",
                scene.code(), mask(phone), safe(ip));
    }

    /** 触发频控（同号冷却 / 小时配额 / IP 配额 / 锁定）。 */
    public void codeRateLimited(SmsScene scene, String phone, String ip, ErrorCode code) {
        log.warn("action=sms.code.rate_limited scene={} phoneMask={} ip={} code={}",
                scene.code(), mask(phone), safe(ip), code == null ? "" : code.code());
    }

    /** 验证码校验成功（登录或 step-up）。 */
    public void verifySucceeded(SmsScene scene, Long userId, String phone, String ip) {
        log.info("action=auth.verify.succeeded scene={} userId={} phoneMask={} ip={}",
                scene.code(), userId == null ? "" : userId, mask(phone), safe(ip));
    }

    /** 验证码校验失败（错误 / 过期 / 锁定）。 */
    public void verifyFailed(SmsScene scene, Long userId, String phone, String ip, ErrorCode code) {
        log.warn("action=auth.verify.failed scene={} userId={} phoneMask={} ip={} code={}",
                scene.code(), userId == null ? "" : userId, mask(phone), safe(ip),
                code == null ? "" : code.code());
    }

    /** 登录成功：记录通道（dev_fixed / sms）与是否新注册，便于识别异常批量建号。 */
    public void loginSucceeded(long userId, String phone, String ip, boolean isNew, boolean viaSms) {
        log.info("action=auth.login.succeeded userId={} phoneMask={} ip={} channel={} newAccount={}",
                userId, mask(phone), safe(ip), viaSms ? "sms" : "dev_fixed", isNew);
    }

    /** 登录被拒（账号禁用 / 真实账号拒绝开发登录 / 测试账号拒绝生产登录等）。 */
    public void loginRejected(String phone, String ip, ErrorCode code, String reason) {
        log.warn("action=auth.login.rejected phoneMask={} ip={} code={} reason={}",
                mask(phone), safe(ip), code == null ? "" : code.code(), safe(reason));
    }

    /**
     * 微信登录成功（W6-2）。
     *
     * <p>{@code channel} 明确区分 {@code wechat} 与 {@code wechat_mock}：
     * Mock 通道不是真实微信认证，聚合告警时必须能一眼分开，否则"微信登录量"会被本地验收数据污染。
     * 不记录 openid（连掩码也不记）：它是平台级用户标识，日志里只需要 userId。
     */
    public void wechatLoginSucceeded(long userId, String ip, boolean isNew, boolean mock) {
        log.info("action=auth.wechat.login.succeeded userId={} ip={} channel={} newAccount={}",
                userId, safe(ip), mock ? "wechat_mock" : "wechat", isNew);
    }

    /** 微信登录被拒（code 无效 / 通道不可用 / 账号禁用）。 */
    public void wechatLoginRejected(String ip, ErrorCode code, String reason) {
        log.warn("action=auth.wechat.login.rejected ip={} code={} reason={}",
                safe(ip), code == null ? "" : code.code(), safe(reason));
    }

    /**
     * 绑定手机号成功（W6-2）。
     *
     * <p>绑定是"把可登录标识追加到账号上"的动作，属于账号安全事件，必须留痕：
     * 事后追查"某账号从哪一刻起可以用新号码登录"只能靠这一条。
     * D-05 的用户操作日志表尚未建（P-05 未授权），因此本阶段落在安全事件日志，
     * 表落地后再补写库留痕（登记在 W6-2 报告遗留项）。
     */
    public void phoneBound(long userId, String phone, String ip) {
        log.info("action=auth.phone.bound userId={} phoneMask={} ip={}",
                userId, mask(phone), safe(ip));
    }

    /** 绑定手机号被拒（验证码错 / 号码已被占用 / 已绑定其它号码）。 */
    public void phoneBindRejected(long userId, String phone, String ip, ErrorCode code, String reason) {
        log.warn("action=auth.phone.bind_rejected userId={} phoneMask={} ip={} code={} reason={}",
                userId, mask(phone), safe(ip), code == null ? "" : code.code(), safe(reason));
    }

    private static String mask(String phone) {
        return phone == null ? "" : PhoneNormalizer.mask(phone);
    }

    private static String safe(String value) {
        return value == null ? "" : value;
    }
}
