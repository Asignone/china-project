package com.zhichi.zhichibackend.module.me.controller;

import com.zhichi.zhichibackend.common.api.ApiResponse;
import com.zhichi.zhichibackend.common.exception.BizException;
import com.zhichi.zhichibackend.common.exception.ErrorCode;
import com.zhichi.zhichibackend.module.me.dto.ProfilePatchRequest;
import com.zhichi.zhichibackend.module.me.service.MeProfileService;
import com.zhichi.zhichibackend.module.me.vo.ProfileVO;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * 我的资料（T14）。路径对齐前端 {@code repositories/account.repository.js}。
 *
 * <p>安全边界：
 * <ul>
 *   <li>身份只来自已验签的 {@code SecurityContext}（JWT 的 {@code sub}），
 *       <b>路径、Query、请求体都不接受 userId</b>——因此天然不存在"查看/修改他人资料"的入口；</li>
 *   <li>{@code /api/v1/me/**} 不在 {@code SecurityPaths} 的公开/可选名单内，
 *       由 {@code anyRequest().authenticated()} 兜住，本接口未放宽任何认证规则；</li>
 *   <li>可写字段由 {@link ProfilePatchRequest} 白名单限定为六个，越权字段（userId/role/status/
 *       isTest/adminVerified/phone/phoneMask/shopId/level…）一律 400/40001。</li>
 * </ul>
 */
@RestController
@RequestMapping("/api/v1/me")
public class MeController {

    private final MeProfileService meProfileService;

    public MeController(MeProfileService meProfileService) {
        this.meProfileService = meProfileService;
    }

    /** 当前用户资料（ProfileVM：UserVM + 资料字段） */
    @GetMapping("/profile")
    public ApiResponse<ProfileVO> profile() {
        return ApiResponse.ok(meProfileService.getProfile(currentUserId()));
    }

    /**
     * 修改当前用户资料：{@code {nickname?, avatarUrl?, gender?, region?, birthday?, bio?}}。
     *
     * <p>未传的字段保持原值；传入允许的空值才清空。校验失败整体拒绝，不产生部分更新。
     *
     * <p>{@code required = false}：空请求体按"没有要改的字段"处理（返回当前资料），
     * 避免因缺少 body 落成 500；非法 JSON 仍由全局处理器转 400。
     */
    @PatchMapping("/profile")
    public ApiResponse<ProfileVO> updateProfile(@RequestBody(required = false) Map<String, Object> body) {
        long userId = currentUserId();
        ProfilePatchRequest patch = ProfilePatchRequest.from(body);
        return ApiResponse.ok(meProfileService.patchProfile(userId, patch));
    }

    /**
     * 当前登录用户 id。
     *
     * <p>必须显式判 {@code instanceof JwtAuthenticationToken}：若某天本路径被误加进公开名单，
     * Spring 注入的会是 {@code AnonymousAuthenticationToken}，只判 {@code != null}
     * 会把它当成已登录用户。取不到合法身份按 40101 拒绝（fail-closed）。
     */
    private static long currentUserId() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (!(authentication instanceof JwtAuthenticationToken jwt)) {
            throw new BizException(ErrorCode.UNAUTHORIZED);
        }
        try {
            return Long.parseLong(jwt.getName());
        } catch (NumberFormatException e) {
            throw new BizException(ErrorCode.UNAUTHORIZED);
        }
    }
}
