package com.zhichi.zhichibackend.module.auth.controller;

import com.zhichi.zhichibackend.common.api.ApiResponse;
import com.zhichi.zhichibackend.common.auth.AdminStepUpService;
import com.zhichi.zhichibackend.common.auth.Identity;
import com.zhichi.zhichibackend.common.auth.TokenRevocationService;
import com.zhichi.zhichibackend.common.exception.BizException;
import com.zhichi.zhichibackend.common.exception.ErrorCode;
import com.zhichi.zhichibackend.module.auth.dto.LoginRequest;
import com.zhichi.zhichibackend.module.auth.dto.SmsCodeRequest;
import com.zhichi.zhichibackend.module.auth.mapper.AdminStepUpMapper;
import com.zhichi.zhichibackend.module.auth.service.ArtisanRoleService;
import com.zhichi.zhichibackend.module.auth.service.AuthService;
import com.zhichi.zhichibackend.module.auth.service.BindPhoneService;
import com.zhichi.zhichibackend.module.auth.service.WechatLoginService;
import com.zhichi.zhichibackend.module.auth.vo.ArtisanRoleVO;
import com.zhichi.zhichibackend.module.auth.vo.BindPhoneVO;
import com.zhichi.zhichibackend.module.auth.vo.LoginVO;
import com.zhichi.zhichibackend.module.auth.vo.SmsCodeVO;
import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 账号与会话。路径对齐 repositories/account.repository.js。
 *
 * <p>P1 已实现：{@code POST /auth/sms-code}（dev 固定码）、{@code POST /auth/login/phone}、
 * {@code GET /auth/session}（会话恢复）、{@code POST /auth/logout}（JWT 无状态登出 + step-up 撤销）。
 *
 * <p>T0-6 已实现管理员二次验证 4 条：{@code POST /auth/admin-verify/sms-code}、
 * {@code POST /auth/admin-verify}、{@code GET /auth/admin-verify}、{@code DELETE /auth/admin-verify}。
 * P3 已实现匠人身份授予/撤销 2 条（{@code POST /auth/artisan/grant|revoke}），
 * 委托 {@link ArtisanRoleService}。
 *
 * <p><b>W6-2</b> 实现最后 2 条：{@code POST /auth/login/wechat}（微信小程序登录，通道可替换）
 * 与 {@code POST /auth/bind-phone}（绑定手机号）。至此本控制器<b>不再有 501 占位</b>。
 */
@RestController
@RequestMapping("/api/v1/auth")
public class AuthController {

    private static final Logger log = LoggerFactory.getLogger(AuthController.class);

    private final AuthService authService;
    private final AdminStepUpService adminStepUpService;
    private final ArtisanRoleService artisanRoleService;
    private final TokenRevocationService tokenRevocationService;
    private final WechatLoginService wechatLoginService;
    private final BindPhoneService bindPhoneService;
    private final Identity identity;

    public AuthController(AuthService authService,
                          AdminStepUpService adminStepUpService,
                          ArtisanRoleService artisanRoleService,
                          TokenRevocationService tokenRevocationService,
                          WechatLoginService wechatLoginService,
                          BindPhoneService bindPhoneService,
                          Identity identity) {
        this.authService = authService;
        this.adminStepUpService = adminStepUpService;
        this.artisanRoleService = artisanRoleService;
        this.tokenRevocationService = tokenRevocationService;
        this.wechatLoginService = wechatLoginService;
        this.bindPhoneService = bindPhoneService;
        this.identity = identity;
    }

    /** 当前会话，前端启动时以 auth:false 调用，失败即视为未登录（T12 实现） */
    @GetMapping("/session")
    public ResponseEntity<ApiResponse<?>> session() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();

        // 方案 §9.4 约束 3：必须显式判 instanceof JwtAuthenticationToken。
        // permitAll 路径下 Spring 会注入 AnonymousAuthenticationToken，
        // 只判 authentication != null 会把匿名误判成已登录。
        if (!(authentication instanceof JwtAuthenticationToken jwtAuth)) {
            // 无 token / 过期 / 签名错误 / 账号禁用四种匿名情形统一返回 40101，
            // 响应体与 RestAuthenticationEntryPoint 完全一致（同 code/message/data/timestamp 结构）。
            ErrorCode ec = ErrorCode.UNAUTHORIZED;
            return ResponseEntity.status(ec.httpStatus())
                    .body(ApiResponse.fail(ec.code(), ec.message()));
        }

        // 身份必须来自已验签的 SecurityContext（JWT 的 sub），不读任何请求参数；
        // jti 同样取自该凭证，用于把 admin_verified 绑定到"这一个会话"
        long userId = Long.parseLong(jwtAuth.getName());
        return ResponseEntity.ok(ApiResponse.ok(authService.session(userId, jwtAuth.getToken().getId())));
    }

    /** 申请验证码：dev 固定码，返回 {devCode, ttl}；含同号冷却与小时配额 */
    @PostMapping("/sms-code")
    public ApiResponse<SmsCodeVO> smsCode(@RequestBody SmsCodeRequest body, HttpServletRequest request) {
        return ApiResponse.ok(authService.sendCode(body, request.getRemoteAddr()));
    }

    /** 手机号 + 验证码登录：返回 {token, tokenType, expiresIn, isNew, user, account} */
    @PostMapping("/login/phone")
    public ApiResponse<LoginVO> loginByPhone(@RequestBody LoginRequest body, HttpServletRequest request) {
        return ApiResponse.ok(authService.login(body, request.getRemoteAddr()));
    }

    /**
     * 微信小程序登录（W6-2）。
     *
     * <p>请求体：{@code {code}}，可选 {@code nickname} / {@code avatar_url}（仅用于新建账号的初始资料）。
     * 返回与手机号登录<b>同构</b>的 {@code {token, tokenType, expiresIn, isNew, user, account}}。
     *
     * <p><b>通道语义</b>：配置了 appid/secret 时走真实 {@code jscode2session}；
     * 否则非生产环境可用 Mock（只认 {@code mock:<openid>}，响应体里 {@code user.isTest=true}）；
     * 两者都不满足时返回 {@code 503/50203}——不存在"伪造微信登录成功"的第三条路径。
     */
    @PostMapping("/login/wechat")
    public ApiResponse<LoginVO> loginByWechat(@RequestBody(required = false) Map<String, Object> body,
                                              HttpServletRequest request) {
        return ApiResponse.ok(wechatLoginService.login(body, request.getRemoteAddr()));
    }

    /**
     * 绑定手机号（W6-2）。
     *
     * <p>请求体 {@code {phone, code}}；验证码走既有 {@code POST /auth/sms-code} 签发。
     * 号码已被其他账号占用 → {@code 409/40901}；已绑定同一号码 → 幂等成功。
     * <b>换绑/解绑不在本批范围</b>，已绑定其它号码时返回 409 并明确提示。
     */
    @PostMapping("/bind-phone")
    public ApiResponse<BindPhoneVO> bindPhone(@RequestBody(required = false) Map<String, Object> body,
                                              HttpServletRequest request) {
        return ApiResponse.ok(bindPhoneService.bind(identity.id(), body, request.getRemoteAddr()));
    }

    /**
     * 登出（技术方案 V2.1.1 §11 / §15，T13；W6-0.2 起改为<b>真吊销</b>）。
     *
     * <p>做两件互相独立的事，顺序固定：
     * <ol>
     *   <li><b>撤销 step-up 会话</b>（T0-6，S-04）：只影响"管理员提权"，与登录凭证无关；</li>
     *   <li><b>吊销当前 token 的 jti</b>（W6-0.2 / 方案 C1）：写入 {@code revoked_token}，
     *       此后该 token 在任何受保护接口上都是 {@code 401/40102}。</li>
     * </ol>
     *
     * <p><b>粒度</b>：只吊销<b>当前这一个</b> token。同一账号在其它设备签发的 token
     * 各有独立 jti，不受影响——这是"单 Token 精确吊销"的定义，不是账号级踢下线。
     *
     * <p><b>失败语义</b>：吊销写入失败会抛 {@code 500/50000}，不返回 {@code true}。
     * 宁可让客户端看到登出失败，也不能出现"提示登出成功、token 仍可用"。
     *
     * <p>旧注释曾写"JWT 无状态、服务端不做吊销"，该说法自 W6-0.2 起已失效。
     */
    @PostMapping("/logout")
    public ApiResponse<Boolean> logout() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        // 能进入此处说明已通过认证；只读 userId 记审计日志，不读取/不回显 token 内容
        String userId = authentication instanceof JwtAuthenticationToken jwt ? jwt.getName() : "unknown";
        adminStepUpService.revoke();
        tokenRevocationService.revokeCurrentToken(TokenRevocationService.REASON_LOGOUT);
        log.info("登出 userId={}（step-up 会话已撤销；当前 token 已写入吊销名单）", userId);
        return ApiResponse.ok(true);
    }

    /**
     * 管理员二次验证 · 发码（T0-6）。
     *
     * <p><b>请求体被完全忽略</b>：手机号只从服务端按 userId 回查 {@code user_identity} 解密，
     * 因此不存在"传别人的号收码"的入口（G7 判据、S-08）。
     */
    @PostMapping("/admin-verify/sms-code")
    public ApiResponse<Map<String, Object>> adminVerifySmsCode(HttpServletRequest request) {
        int ttl = adminStepUpService.sendCode(request.getRemoteAddr());
        return ApiResponse.ok(Map.of("ttl", ttl));
    }

    /** 管理员二次验证 · 校验验证码，成功即写入 step-up 会话（绑定当前 jti）。 */
    @PostMapping("/admin-verify")
    public ApiResponse<Map<String, Object>> adminVerify(@RequestBody(required = false) Map<String, Object> body,
                                                        HttpServletRequest request) {
        String code = body == null || body.get("code") == null ? null : String.valueOf(body.get("code")).trim();
        LocalDateTime expiresAt = adminStepUpService.verify(
                code, request.getRemoteAddr(), request.getHeader("User-Agent"));
        return ApiResponse.ok(Map.of("verified", true, "expiresAt", expiresAt.toString()));
    }

    /**
     * 管理员二次验证 · 查询当前状态（前端进门判断用）。
     *
     * <p>{@code verified} 是<b>服务端实时状态</b>，与 {@code admin_step_up_session} 一致；
     * 过期/撤销后立即变 false，前端只负责按 40302 重新弹门，不自行缓存布尔值。
     */
    @GetMapping("/admin-verify")
    public ApiResponse<Map<String, Object>> adminVerifyStatus() {
        AdminStepUpMapper.AdminStepUpRow session = adminStepUpService.currentSession();
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("required", adminStepUpService.required());
        data.put("verified", session != null);
        data.put("expiresAt", session == null ? "" : session.getExpiresAt().toString());
        return ApiResponse.ok(data);
    }

    /** 管理员二次验证 · 主动退出管理员态（撤销当前 jti 的会话，幂等）。 */
    @DeleteMapping("/admin-verify")
    public ApiResponse<Boolean> adminVerifyRevoke() {
        adminStepUpService.revoke();
        return ApiResponse.ok(true);
    }

    /**
     * 授予匠人身份（P3 · 匠人审核）。
     *
     * <p>body：{@code {user_id}} 或 {@code {user_no}}（二者取其一，{@code user_id} 优先）。
     * <b>不接受</b> {@code role}：本接口只处理 {@code artisan}，不允许借此授予 {@code admin}。
     *
     * <p>本路径不在 {@code /admin/**} 下，因此 step-up 拦截器不覆盖它——角色门必须在控制器显式判，
     * 否则顾客能给自己发匠人身份。这也是权限矩阵 §2.1 把本路由登记为 {@code ADMIN}（不含 step-up）的原因。
     */
    @PostMapping("/artisan/grant")
    public ApiResponse<ArtisanRoleVO> grantArtisan(@RequestBody(required = false) Map<String, Object> body) {
        requireAdminRole();
        return ApiResponse.ok(artisanRoleService.grant(pickLong(body, "user_id"), pickString(body, "user_no")));
    }

    /** 撤销匠人身份（P3）：名下仍有店铺时 409，撤销成功后该账号 step-up 会话一并失效。 */
    @PostMapping("/artisan/revoke")
    public ApiResponse<ArtisanRoleVO> revokeArtisan(@RequestBody(required = false) Map<String, Object> body) {
        requireAdminRole();
        return ApiResponse.ok(artisanRoleService.revoke(pickLong(body, "user_id"), pickString(body, "user_no")));
    }

    /** 角色门：身份只取自已验签凭证（{@link com.zhichi.zhichibackend.common.auth.Identity}）。 */
    private void requireAdminRole() {
        if (!identity.hasRole("admin")) {
            throw new BizException(ErrorCode.FORBIDDEN);
        }
    }

    /** 宽松取整：兼容 JSON 数字、数字字符串；无法解析按"未提供"处理（由 Service 报 400）。 */
    private static Long pickLong(Map<String, Object> body, String key) {
        if (body == null) {
            return null;
        }
        Object v = body.get(key);
        if (v == null) {
            return null;
        }
        if (v instanceof Number n) {
            return n.longValue();
        }
        String s = String.valueOf(v).trim();
        if (s.isEmpty()) {
            return null;
        }
        try {
            return Long.parseLong(s);
        } catch (NumberFormatException e) {
            throw BizException.invalidParam(key + " 必须是数字");
        }
    }

    private static String pickString(Map<String, Object> body, String key) {
        if (body == null) {
            return null;
        }
        Object v = body.get(key);
        if (v == null) {
            return null;
        }
        String s = String.valueOf(v).trim();
        return s.isEmpty() ? null : s;
    }
}
