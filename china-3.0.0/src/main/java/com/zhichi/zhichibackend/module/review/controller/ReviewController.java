package com.zhichi.zhichibackend.module.review.controller;

import com.zhichi.zhichibackend.common.api.ApiResponse;
import com.zhichi.zhichibackend.common.auth.Identity;
import com.zhichi.zhichibackend.module.review.service.ReviewService;
import com.zhichi.zhichibackend.module.review.vo.PendingReviewVO;
import com.zhichi.zhichibackend.module.review.vo.ReviewVO;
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
 * 作品评价。路径对齐 repositories/review.repository.js。
 *
 * <pre>
 * GET  /api/v1/products/{id}/reviews   公开：作品评价列表
 * POST /api/v1/reviews                 登录 + 已完成订单：提交评价
 * GET  /api/v1/reviews/mine/orders     登录：待评价订单行
 * POST /api/v1/reviews/mine/orders     登录：标记已评价（幂等核对，无独立标记表）
 * </pre>
 *
 * <p><b>归属只在服务端判</b>：评价资格 = 订单 {@code buyer_user_id} == 当前登录人，
 * 请求体里没有 userId/user 字段（传了按"不支持的字段"400）。
 *
 * <p><b>为什么 {@code POST /reviews/mine/orders} 不再是 501</b>：审计报告曾建议删除它
 * （"无落点"）。本批保留路由（路由总数不动）并实现为幂等核对——落点是
 * {@code product_review.order_item_id}，不新建标记表。
 */
@RestController
@RequestMapping("/api/v1")
public class ReviewController {

    private static final int MAX_LIMIT = 100;

    private final ReviewService reviewService;
    private final Identity identity;

    public ReviewController(ReviewService reviewService, Identity identity) {
        this.reviewService = reviewService;
        this.identity = identity;
    }

    /** 作品评价列表（公开） */
    @GetMapping("/products/{id}/reviews")
    public ApiResponse<List<ReviewVO>> byProduct(@PathVariable Long id,
                                                @RequestParam(required = false, defaultValue = "50") int limit) {
        return ApiResponse.ok(reviewService.byProduct(id, limit));
    }

    /** 提交评价：需要登录 + 已完成订单商品行 */
    @PostMapping("/reviews")
    public ApiResponse<ReviewVO> create(@RequestBody(required = false) Map<String, Object> body) {
        return ApiResponse.ok(reviewService.create(identity.id(), body));
    }

    /** 待评价订单行 */
    @GetMapping("/reviews/mine/orders")
    public ApiResponse<List<PendingReviewVO>> pendingOrders(
            @RequestParam(required = false, defaultValue = "50") int limit) {
        return ApiResponse.ok(reviewService.pendingOrders(identity.id(), Math.min(MAX_LIMIT, limit)));
    }

    /** 标记订单已评价（幂等核对） */
    @PostMapping("/reviews/mine/orders")
    public ApiResponse<Map<String, Object>> markReviewed(
            @RequestBody(required = false) Map<String, Object> body) {
        return ApiResponse.ok(reviewService.markReviewed(identity.id(), body));
    }
}
