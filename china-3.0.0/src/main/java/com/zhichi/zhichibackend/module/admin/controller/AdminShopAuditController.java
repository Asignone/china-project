package com.zhichi.zhichibackend.module.admin.controller;

import com.zhichi.zhichibackend.common.api.ApiResponse;
import com.zhichi.zhichibackend.common.api.PageResult;
import com.zhichi.zhichibackend.module.admin.dto.QualificationReviewRequest;
import com.zhichi.zhichibackend.module.admin.dto.ShopAuditQuery;
import com.zhichi.zhichibackend.module.admin.dto.ShopStatusRequest;
import com.zhichi.zhichibackend.module.admin.service.ShopAuditService;
import com.zhichi.zhichibackend.module.admin.vo.AdminQualificationVO;
import com.zhichi.zhichibackend.module.admin.vo.AdminShopVO;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/**
 * 平台后台 · 店铺审核与资质审核（P3 · 店铺与匠人审核）。
 *
 * <p><b>四条路由全部在 {@code /api/v1/admin/**}，不需要改 {@code SecurityPaths}</b>：
 * 角色门（{@code ROLE_ADMIN}）与 step-up 拦截器都是既有基础设施，本控制器不重复判权限，
 * 也不读任何身份参数。
 *
 * <pre>
 * GET  /api/v1/admin/shops                                        店铺队列（全状态 + 测试店）
 * POST /api/v1/admin/shops/{shopId}/status                        {to: active|suspended, note}
 * GET  /api/v1/admin/shops/{shopId}/qualifications                资质文件（含已审）
 * POST /api/v1/admin/shops/{shopId}/qualifications/{docId}/review {decision: passed|rejected, note}
 * </pre>
 *
 * <p><b>注意路径不冲突</b>：{@code /admin/shops/applications} 由
 * {@link AdminShopApplicationController} 承担（入驻申请），与 {@code /admin/shops} 是两条独立资源。
 */
@RestController
@RequestMapping("/api/v1/admin/shops")
public class AdminShopAuditController {

    private final ShopAuditService service;

    public AdminShopAuditController(ShopAuditService service) {
        this.service = service;
    }

    /**
     * 店铺队列。
     *
     * @param status  pending / active / suspended / closed；空 = 全部
     * @param keyword 店铺名 / 店铺编号 / 店主昵称 模糊匹配
     * @param isTest  true 只看测试店，false 只看正式店，空 = 不限
     */
    @GetMapping
    public ApiResponse<PageResult<AdminShopVO>> list(
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String keyword,
            @RequestParam(name = "is_test", required = false) Boolean isTest,
            @RequestParam(required = false, defaultValue = "1") int page,
            @RequestParam(name = "page_size", required = false, defaultValue = "20") int pageSize) {

        ShopAuditQuery query = new ShopAuditQuery();
        query.setStatus(status);
        query.setKeyword(keyword);
        query.setIsTest(isTest);
        query.setPage(page);
        query.setPageSize(pageSize);
        return ApiResponse.ok(service.list(query));
    }

    /** 店铺状态变更：active ⇄ suspended（pending → active 视为审核通过）。 */
    @PostMapping("/{shopId}/status")
    public ApiResponse<AdminShopVO> changeStatus(@PathVariable long shopId,
                                                 @RequestBody(required = false) Map<String, Object> body) {
        return ApiResponse.ok(service.changeStatus(shopId, ShopStatusRequest.from(body)));
    }

    @GetMapping("/{shopId}/qualifications")
    public ApiResponse<List<AdminQualificationVO>> qualifications(@PathVariable long shopId) {
        return ApiResponse.ok(service.qualifications(shopId));
    }

    /** 资质审核：只有 pending 可审，驳回必须给原因。 */
    @PostMapping("/{shopId}/qualifications/{docId}/review")
    public ApiResponse<AdminQualificationVO> reviewQualification(
            @PathVariable long shopId,
            @PathVariable long docId,
            @RequestBody(required = false) Map<String, Object> body) {
        return ApiResponse.ok(service.reviewQualification(
                shopId, docId, QualificationReviewRequest.from(body)));
    }
}
