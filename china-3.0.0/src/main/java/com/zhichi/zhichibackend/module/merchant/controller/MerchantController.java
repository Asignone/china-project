package com.zhichi.zhichibackend.module.merchant.controller;

import com.zhichi.zhichibackend.common.api.ApiResponse;
import com.zhichi.zhichibackend.common.auth.Identity;
import com.zhichi.zhichibackend.common.exception.BizException;
import com.zhichi.zhichibackend.module.merchant.vo.MyShopVO;
import com.zhichi.zhichibackend.module.shop.mapper.ShopMapper;
import com.zhichi.zhichibackend.module.shop.service.ShopProfileService;
import com.zhichi.zhichibackend.module.shop.vo.ShopProfileVO;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/**
 * 匠人端店铺：店铺列表 / 当前店铺 / 基础资料 / 装修。
 *
 * <p><b>U-10（一人多店）已裁决</b>：一家账号可以有多家店，因此：
 * <ul>
 *   <li>提供真实店铺列表 {@code GET /merchant/shops}；</li>
 *   <li>当前操作店铺由前端选择并显式携带（{@code shopId} / 路径里的 {@code sid}）；</li>
 *   <li><b>绝不</b>默认取第一家：{@code GET /merchant/shop} 在多店且未指定 shopId 时返回 400，
 *       而不是用执行计划替你选一家；</li>
 *   <li>所有写接口都从认证上下文取 userId，再校验目标店铺成员关系（{@code ShopGuard}），
 *       不信任前端传来的用户 id 或"这家店是我的"这类声明。</li>
 * </ul>
 *
 * <p><b>路由分工（P1 迁移后）</b>：
 * <pre>
 * GET   /merchant/shops                  我的店铺列表（0..N）
 * GET   /merchant/shop?shopId=           指定店铺；未指定且仅 1 家时返回该店，0 家返回 null
 * GET   /merchant/shops/{sid}/profile    管理端读装修（允许测试店）
 * PATCH /shops/{sid}                     基础资料（名称/简介/城市/创立年份）
 * PATCH /shops/{sid}/profile             装修（头像/封面/视频/介绍图）
 * GET   /shops/{sid}/profile             公开形象（ShopController，无需登录）
 * GET   /products/{id}/profile           作品装修读（P2 实装，见 ProductManageController）
 * PATCH /products/{id}/profile           作品装修写（P2 实装；原 PATCH /products/{id} 已迁移）
 * </pre>
 * 迁移原因：P2 要在 {@code ProductController} 增加 {@code PATCH /products/{id}}（基础资料），
 * 若装修仍占用同一路径，Spring 启动即 {@code Ambiguous mapping}。P1 先迁走，P2 才可能启动。
 * P2 起作品装修已由 {@code ProductManageController} 实装，本类不再保留 501 占位。
 */
@RestController
@RequestMapping("/api/v1")
public class MerchantController {

    private final ShopMapper shopMapper;
    private final Identity identity;
    private final ShopProfileService shopProfileService;

    public MerchantController(ShopMapper shopMapper, Identity identity, ShopProfileService shopProfileService) {
        this.shopMapper = shopMapper;
        this.identity = identity;
        this.shopProfileService = shopProfileService;
    }

    /* ============================================================
     * 1. 我的店铺（列表 / 单选）
     * ============================================================ */

    /**
     * 我的店铺列表。
     *
     * <p>0 家返回空数组（未开店是合法状态，不是错误）；包含本人名下的测试店铺
     * （店主必须能在管理端看到并编辑自己的测试店）。
     */
    @GetMapping("/merchant/shops")
    public ApiResponse<List<MyShopVO>> myShops() {
        return ApiResponse.ok(shopMapper.selectMyShops(identity.id()).stream()
                .map(MyShopVO::from)
                .toList());
    }

    /**
     * 指定店铺（或唯一店铺）。
     *
     * <p>三种返回：
     * <ul>
     *   <li>带 {@code shopId}：是成员则返回该店，否则 404（不暴露"这家店存在"）；</li>
     *   <li>不带且 0 家：200 + {@code data:null}；</li>
     *   <li>不带且 ≥2 家：400（多店必须显式选择，<b>不默认第一家</b>）。</li>
     * </ul>
     */
    @GetMapping("/merchant/shop")
    public ApiResponse<MyShopVO> myShop(@RequestParam(name = "shopId", required = false) Long shopId) {
        if (shopId != null) {
            ShopMapper.MyShopRow row = shopMapper.selectByIdForMember(shopId, identity.id());
            if (row == null) {
                throw BizException.notFound("店铺");
            }
            return ApiResponse.ok(MyShopVO.from(row));
        }
        List<MyShopVO> shops = shopMapper.selectMyShops(identity.id()).stream()
                .map(MyShopVO::from)
                .toList();
        if (shops.isEmpty()) {
            return ApiResponse.ok(null);
        }
        if (shops.size() > 1) {
            throw BizException.invalidParam("当前账号有多家店铺，请先选择店铺（shopId）");
        }
        return ApiResponse.ok(shops.get(0));
    }

    /** 管理端读装修：允许测试店，需成员身份。 */
    @GetMapping("/merchant/shops/{sid}/profile")
    public ApiResponse<ShopProfileVO> memberProfile(@PathVariable String sid) {
        return ApiResponse.ok(shopProfileService.memberProfile(sid));
    }

    /* ============================================================
     * 2. 写：基础资料 / 装修
     * ============================================================ */

    /** 基础资料（白名单字段见 {@link ShopProfileService}）。 */
    @PatchMapping("/shops/{sid}")
    public ApiResponse<ShopProfileVO> updateShop(@PathVariable String sid,
                                                 @RequestBody(required = false) Map<String, Object> body) {
        return ApiResponse.ok(shopProfileService.updateBasic(sid, body));
    }

    /**
     * 装修（头像 / 封面 / 视频 / 介绍图）。
     *
     * <p>路径从 {@code PATCH /shops/{sid}} 迁到 {@code /profile}：原路径留给"基础资料"，
     * 两个域不再共用同一个端点（否则一次 PATCH 无法判断该走哪套白名单）。
     */
    @PatchMapping("/shops/{sid}/profile")
    public ApiResponse<ShopProfileVO> updateShopProfile(@PathVariable String sid,
                                                        @RequestBody(required = false) Map<String, Object> body) {
        return ApiResponse.ok(shopProfileService.updateProfile(sid, body));
    }

    /* ============================================================
     * 3. 作品装修：P2 已迁至 ProductManageController
     *    （GET/PATCH /products/{id}/profile），本类不再注册该路径，
     *    否则与 ProductManageController 冲突为 Ambiguous mapping。
     * ============================================================ */
}
