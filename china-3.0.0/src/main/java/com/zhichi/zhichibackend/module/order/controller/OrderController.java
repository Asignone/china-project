package com.zhichi.zhichibackend.module.order.controller;

import com.zhichi.zhichibackend.common.api.ApiResponse;
import com.zhichi.zhichibackend.common.api.PageResult;
import com.zhichi.zhichibackend.common.auth.Identity;
import com.zhichi.zhichibackend.module.order.dto.OrderListQuery;
import com.zhichi.zhichibackend.module.order.service.OrderQueryService;
import com.zhichi.zhichibackend.module.order.service.OrderService;
import com.zhichi.zhichibackend.module.order.vo.LogisticsVO;
import com.zhichi.zhichibackend.module.order.vo.OrderListVO;
import com.zhichi.zhichibackend.module.order.vo.OrderVO;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * 订单（W6-4 写 + P0-1 读）。
 *
 * <pre>
 * GET   /api/v1/orders                  列表（as=buyer|seller、status、分页）
 * GET   /api/v1/orders/{no}             详情（买家 / 店铺成员 / 管理员）
 * GET   /api/v1/orders/{no}/logistics   物流（未发货返回 200 + 空列表，不伪造轨迹）
 * POST  /api/v1/orders                  下单（服务端计价 + 库存 + 券核销 + 幂等）
 * POST  /api/v1/orders/{no}/status      {to, note?} 状态流转（只有三条边，to=paid 一律 409）
 * PATCH /api/v1/orders/{no}             改单（只允许留言 + 收货快照，且仅 unpaid）
 * </pre>
 *
 * <p><b>金额口径</b>：{@code goods_amount − coupon_discount_amount + shipping_fee = payable_amount}
 * 全部由服务端按库中价格重算；请求体里没有金额字段，出现即 400（见 {@code OrderCreateInput}）。
 *
 * <p><b>读侧分离</b>：三个 GET 走 {@link OrderQueryService}（无事务、无锁），
 * 写接口走 {@link OrderService}。这样"哪些路径会改库"可以一眼看清。
 *
 * <p><b>支付</b>：不在本控制器——Mock 支付独立在
 * {@code module/payment/controller/MockPaymentController}（仅非生产注册），
 * 避免"订单状态接口"承担资金语义（F-06）。
 */
@RestController
@RequestMapping("/api/v1/orders")
public class OrderController {

    private final OrderService orderService;
    private final OrderQueryService orderQueryService;
    private final Identity identity;

    public OrderController(OrderService orderService,
                           OrderQueryService orderQueryService,
                           Identity identity) {
        this.orderService = orderService;
        this.orderQueryService = orderQueryService;
        this.identity = identity;
    }

    /**
     * 订单列表。
     *
     * @param status 7 个库值之一；空 = 全部（传 done/afterSale 等别名会 400）
     * @param as     buyer（默认）/ seller；管理员忽略此参数
     */
    @GetMapping
    public ApiResponse<PageResult<OrderListVO>> list(
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String as,
            @RequestParam(required = false, defaultValue = "1") int page,
            @RequestParam(name = "page_size", required = false, defaultValue = "20") int pageSize) {

        OrderListQuery query = new OrderListQuery();
        query.setStatus(status);
        query.setAs(as);
        query.setPage(page);
        query.setPageSize(pageSize);
        return ApiResponse.ok(orderQueryService.list(identity.id(), identity.hasRole("admin"), query));
    }

    @GetMapping("/{no}")
    public ApiResponse<OrderVO> detail(@PathVariable String no) {
        return ApiResponse.ok(orderQueryService.detail(identity.id(), identity.hasRole("admin"), no));
    }

    @GetMapping("/{no}/logistics")
    public ApiResponse<LogisticsVO> logistics(@PathVariable String no) {
        return ApiResponse.ok(orderQueryService.logistics(identity.id(), identity.hasRole("admin"), no));
    }

    @PostMapping
    public ApiResponse<OrderVO> create(@RequestBody(required = false) Map<String, Object> body) {
        return ApiResponse.ok(orderService.create(identity.id(), body));
    }

    @PostMapping("/{no}/status")
    public ApiResponse<OrderVO> changeStatus(@PathVariable String no,
                                             @RequestBody(required = false) Map<String, Object> body) {
        return ApiResponse.ok(orderService.changeStatus(
                identity.id(), identity.hasRole("admin"), no, body));
    }

    @PatchMapping("/{no}")
    public ApiResponse<OrderVO> patch(@PathVariable String no,
                                      @RequestBody(required = false) Map<String, Object> body) {
        return ApiResponse.ok(orderService.patch(identity.id(), no, body));
    }
}
