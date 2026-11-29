package com.zhichi.zhichibackend.module.admin.controller;

import com.zhichi.zhichibackend.common.api.ApiResponse;
import com.zhichi.zhichibackend.common.api.PageResult;
import com.zhichi.zhichibackend.module.admin.dto.ApplicationAuditQuery;
import com.zhichi.zhichibackend.module.admin.dto.ShopApplicationDecideRequest;
import com.zhichi.zhichibackend.module.admin.service.ShopApplicationDecideService;
import com.zhichi.zhichibackend.module.admin.service.ShopApplicationQueryService;
import com.zhichi.zhichibackend.module.admin.vo.AdminShopApplicationVO;
import com.zhichi.zhichibackend.module.admin.vo.ShopApplicationDecideVO;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * 平台后台 · 入驻审批（T0-5 决策 + P3 审核队列）。
 *
 * <p>路径：{@code POST /api/v1/admin/shops/applications/{no}/decide}，body {@code {decision, note}}。
 * 落在 {@code /admin/**}，由 SecurityConfig 要求 {@code ROLE_ADMIN}，顾客/匠人一律 403。
 *
 * <p>P3 补 {@code GET /api/v1/admin/shops/applications}：审核台需要"先看到队列再决定"，
 * 此前只有 decide、没有列表，等于只能靠脚本拿 apply_no。列表只读，不新增写入路径。
 */
@RestController
@RequestMapping("/api/v1/admin/shops/applications")
public class AdminShopApplicationController {

    private final ShopApplicationDecideService decideService;
    private final ShopApplicationQueryService queryService;

    public AdminShopApplicationController(ShopApplicationDecideService decideService,
                                          ShopApplicationQueryService queryService) {
        this.decideService = decideService;
        this.queryService = queryService;
    }

    /**
     * 待审队列（跨申请人）。
     *
     * @param status  pending（默认）/ approved / rejected / withdrawn；传空串 = 全部
     * @param keyword 申请单号 / 店铺名 / 联系人 模糊匹配
     */
    @GetMapping
    public ApiResponse<PageResult<AdminShopApplicationVO>> list(
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false, defaultValue = "1") int page,
            @RequestParam(name = "page_size", required = false, defaultValue = "20") int pageSize) {

        ApplicationAuditQuery query = new ApplicationAuditQuery();
        // 参数缺省时保留 DTO 的默认值 pending；传了空串才表示"不过滤"
        if (status != null) {
            query.setStatus(status);
        }
        query.setKeyword(keyword);
        query.setPage(page);
        query.setPageSize(pageSize);
        return ApiResponse.ok(queryService.list(query));
    }

    /** 审批决策：approved / rejected。 */
    @PostMapping("/{no}/decide")
    public ApiResponse<ShopApplicationDecideVO> decide(@PathVariable("no") String no,
                                                       @RequestBody(required = false) Map<String, Object> body) {
        return ApiResponse.ok(decideService.decide(no, ShopApplicationDecideRequest.from(body)));
    }
}
