package com.zhichi.zhichibackend.module.trace.controller;

import com.zhichi.zhichibackend.common.api.ApiResponse;
import com.zhichi.zhichibackend.module.trace.service.TraceService;
import com.zhichi.zhichibackend.module.trace.vo.TraceVO;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 商品溯源查询。
 *
 * <pre>
 * GET /api/v1/products/{id}/trace   作品详情页「查看溯源」
 * GET /api/v1/trace/{traceCode}     扫码 / 手动输入溯源码查询
 * </pre>
 */
@RestController
@RequestMapping("/api/v1")
public class TraceController {

    private final TraceService traceService;

    public TraceController(TraceService traceService) {
        this.traceService = traceService;
    }

    @GetMapping("/products/{id}/trace")
    public ApiResponse<TraceVO> byProduct(@PathVariable Long id) {
        return ApiResponse.ok(traceService.byProductId(id));
    }

    @GetMapping("/trace/{traceCode}")
    public ApiResponse<TraceVO> byCode(@PathVariable String traceCode) {
        return ApiResponse.ok(traceService.byCode(traceCode));
    }
}
