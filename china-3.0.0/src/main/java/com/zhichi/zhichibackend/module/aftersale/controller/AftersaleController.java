package com.zhichi.zhichibackend.module.aftersale.controller;

import com.zhichi.zhichibackend.common.api.ApiResponse;
import com.zhichi.zhichibackend.common.auth.Identity;
import com.zhichi.zhichibackend.module.aftersale.service.AftersaleService;
import com.zhichi.zhichibackend.module.aftersale.vo.AftersaleVO;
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
 * 售后 / 仲裁（W6-6，**不含退款执行**）。路径对齐 repositories/aftersale.repository.js。
 *
 * <pre>
 * GET  /api/v1/aftersales                列表（买家/商家/平台三视角，服务层判）
 * POST /api/v1/aftersales                买家发起售后申请（落 pending，不碰资金）
 * GET  /api/v1/aftersales/{no}           详情（归属隔离，无视角 404）
 * POST /api/v1/aftersales/{no}/status    状态流转（仅非退款边 agreed/rejected）
 * </pre>
 *
 * <p><b>退款边界</b>：{@code refunding}/{@code done} 等退款节点、{@code refund_transaction}、
 * 订单 {@code refunding} 状态一律不在本控制器暴露——退款执行按 D-07/D-08/P-06 硬阻塞。
 *
 * <p><b>权限</b>：路由只要求登录态；买家/商家/平台的归属与角色内判在服务层完成。
 */
@RestController
@RequestMapping("/api/v1/aftersales")
public class AftersaleController {

    private final AftersaleService aftersaleService;
    private final Identity identity;

    public AftersaleController(AftersaleService aftersaleService, Identity identity) {
        this.aftersaleService = aftersaleService;
        this.identity = identity;
    }

    @GetMapping
    public ApiResponse<List<AftersaleVO>> list(
            @RequestParam(name = "order_no", required = false) String orderNo) {
        return ApiResponse.ok(aftersaleService.list(orderNo));
    }

    @PostMapping
    public ApiResponse<AftersaleVO> create(@RequestBody(required = false) Map<String, Object> body) {
        return ApiResponse.ok(aftersaleService.create(identity.id(), body));
    }

    @GetMapping("/{no}")
    public ApiResponse<AftersaleVO> detail(@PathVariable String no) {
        return ApiResponse.ok(aftersaleService.detail(no));
    }

    @PostMapping("/{no}/status")
    public ApiResponse<AftersaleVO> changeStatus(@PathVariable String no,
                                                @RequestBody(required = false) Map<String, Object> body) {
        return ApiResponse.ok(aftersaleService.changeStatus(no, body));
    }
}
