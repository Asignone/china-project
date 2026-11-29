package com.zhichi.zhichibackend.module.coupon.controller;

import com.zhichi.zhichibackend.common.api.ApiResponse;
import com.zhichi.zhichibackend.common.auth.Identity;
import com.zhichi.zhichibackend.common.exception.BizException;
import com.zhichi.zhichibackend.module.coupon.service.CouponScopeService;
import com.zhichi.zhichibackend.module.coupon.service.CouponService;
import com.zhichi.zhichibackend.module.coupon.vo.CouponClaimVO;
import com.zhichi.zhichibackend.module.coupon.vo.CouponTemplateVO;
import com.zhichi.zhichibackend.module.coupon.vo.ShopCouponScopeVO;
import com.zhichi.zhichibackend.module.coupon.vo.UserCouponVO;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/**
 * 优惠券：模板（运营）、我的券（用户）、店铺券范围（W6-3 实装 6 条写接口）。
 *
 * <pre>
 * POST   /api/v1/coupons/templates               ADMIN + step-up  新建模板
 * PATCH  /api/v1/coupons/templates/{id}          ADMIN + step-up  编辑（已发放锁定关键字段）
 * POST   /api/v1/coupons/templates/{id}/toggle   ADMIN + step-up  上下架（幂等）
 * DELETE /api/v1/coupons/templates/{id}          ADMIN + step-up  删除（已发放 409）
 * POST   /api/v1/coupons/{tplId}/claim           登录态            领取
 * PUT    /api/v1/shops/{sid}/coupon-scopes/{tplId} ARTISAN|ADMIN + 成员  店铺接受设置
 * </pre>
 *
 * <p><b>权限分区的关键点</b>：模板四条写路由不在 {@code /api/v1/admin/**} 下（前端契约如此），
 * 因此必须显式登记到 {@code SecurityPaths.ADMIN_AREA}（角色门）+ {@code WebConfig} 的
 * "仅写方法生效"的 step-up 注册。<b>为什么只对写方法生效</b>：同一路径上的 GET 是 C 端
 * 浏览可用券的入口，若按路径整体要求 step-up，会把只读访问也变成 40302。
 *
 * <p><b>读接口仍为 501</b>：{@code GET /coupons/templates}、{@code GET /coupons/mine}、
 * {@code GET /shops/{sid}/coupon-scopes} 等属读侧交付面，本批不实装。
 *
 * <p><b>W6-4 变更</b>：{@code POST /coupons/mine/{id}/consume} <b>已移除</b>（契约冻结 F-04）——
 * 核销改为下单事务的一部分（{@code OrderService.create}）。路由总数 135 → 134。
 * 移除而不保留 501 占位的原因：留着一个"前端仍可调用"的核销入口，
 * 等于允许绕过订单直接消耗券，与 F-04 的"核销必须与订单同事务"直接冲突。
 */
@RestController
@RequestMapping("/api/v1")
public class CouponController {

    private final CouponService couponService;
    private final CouponScopeService couponScopeService;
    private final Identity identity;

    public CouponController(CouponService couponService,
                            CouponScopeService couponScopeService,
                            Identity identity) {
        this.couponService = couponService;
        this.couponScopeService = couponScopeService;
        this.identity = identity;
    }

    /* ---------- 券模板（运营） ---------- */

    @GetMapping("/coupons/templates")
    public ApiResponse<List<CouponTemplateVO>> templates(
            @RequestParam(required = false) Integer enabled,
            @RequestParam(required = false) String type) {
        boolean admin = identity.hasRole("admin");
        // 管理员传 userId=null 看全量；顾客看"能领"的。enabled=1 时额外只保留启用中。
        Boolean enabledOnly = enabled != null && enabled == 1;
        return ApiResponse.ok(couponService.templates(admin ? null : identity.id(), admin,
                type, enabledOnly));
    }

    @GetMapping("/coupons/templates/{id}")
    public ApiResponse<CouponTemplateVO> template(@PathVariable String id) {
        boolean admin = identity.hasRole("admin");
        return ApiResponse.ok(couponService.template(parseId(id),
                admin ? null : identity.id(), admin));
    }

    @PostMapping("/coupons/templates")
    public ApiResponse<CouponTemplateVO> createTemplate(@RequestBody(required = false) Map<String, Object> body) {
        return ApiResponse.ok(couponService.create(identity.id(), body));
    }

    @PatchMapping("/coupons/templates/{id}")
    public ApiResponse<CouponTemplateVO> updateTemplate(@PathVariable String id,
                                                        @RequestBody(required = false) Map<String, Object> body) {
        return ApiResponse.ok(couponService.update(parseId(id), body));
    }

    @PostMapping("/coupons/templates/{id}/toggle")
    public ApiResponse<CouponTemplateVO> toggleTemplate(@PathVariable String id,
                                                        @RequestBody(required = false) Map<String, Object> body) {
        return ApiResponse.ok(couponService.toggle(parseId(id), body));
    }

    @DeleteMapping("/coupons/templates/{id}")
    public ApiResponse<Boolean> removeTemplate(@PathVariable String id) {
        couponService.delete(parseId(id));
        return ApiResponse.ok(Boolean.TRUE);
    }

    /* ---------- 我的券 ---------- */

    @GetMapping("/coupons/mine")
    public ApiResponse<List<UserCouponVO>> mine(
            @RequestParam(required = false) String status) {
        return ApiResponse.ok(couponService.mine(identity.id(), status));
    }

    @PostMapping("/coupons/{tplId}/claim")
    public ApiResponse<CouponClaimVO> claim(@PathVariable String tplId) {
        return ApiResponse.ok(couponService.claim(identity.id(), tplId));
    }

    /* ---------- 店铺券范围 ---------- */

    @GetMapping("/shops/{sid}/coupon-scopes")
    public ApiResponse<List<ShopCouponScopeVO>> shopScopes(@PathVariable String sid) {
        return ApiResponse.ok(couponScopeService.list(sid));
    }

    @GetMapping("/shops/{sid}/coupon-scopes/{tplId}")
    public ApiResponse<ShopCouponScopeVO> shopScope(@PathVariable String sid, @PathVariable String tplId) {
        return ApiResponse.ok(couponScopeService.readByShopNo(sid, parseId(tplId)));
    }

    @PutMapping("/shops/{sid}/coupon-scopes/{tplId}")
    public ApiResponse<ShopCouponScopeVO> setShopScope(@PathVariable String sid,
                                                       @PathVariable String tplId,
                                                       @RequestBody(required = false) Map<String, Object> body) {
        return ApiResponse.ok(couponScopeService.setScope(sid, tplId, body));
    }

    /** 路径 id 解析：非数字按 404（与 AddressController 同一口径，不泄露解析细节）。 */
    private static long parseId(String raw) {
        try {
            return Long.parseLong(raw);
        } catch (NumberFormatException e) {
            throw BizException.notFound("券模板");
        }
    }
}
