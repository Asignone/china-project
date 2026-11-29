package com.zhichi.zhichibackend.module.payment.controller;

import com.zhichi.zhichibackend.common.api.ApiResponse;
import com.zhichi.zhichibackend.common.auth.Identity;
import com.zhichi.zhichibackend.module.payment.service.PaymentService;
import com.zhichi.zhichibackend.module.payment.vo.PaymentResultVO;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Mock 支付入口（W6-4，<b>仅在 mock 开启时注册</b>）。
 *
 * <pre>POST /api/v1/orders/{no}/mock-pay</pre>
 *
 * <p><b>为什么用 {@code @ConditionalOnProperty} 而不是运行期判断</b>：
 * mock 关闭时该 Bean 根本不创建，路由不存在 → 请求直接 404。
 * 运行期 if 判断仍会留下一条可被探测的路由，且一旦判断写错就是资金事故。
 * 单一环境配置体系（W8）下，开关是 {@code PAYMENT_MOCK_ENABLED}——本地置 true，客户部署置 false。
 *
 * <p><b>它不是"状态接口的别名"</b>（F-06）：
 * <ul>
 *   <li>不接受任何目标状态参数；</li>
 *   <li>只做"确认这一笔支付"，写 {@code payment_transaction} 并以 system 身份记流水；</li>
 *   <li>只有买家本人、只有 {@code unpaid} 订单、只有未过期订单能成功；</li>
 *   <li>重复调用返回 200 + {@code idempotent=true}，不产生第二条成功交易。</li>
 * </ul>
 *
 * <p>本路由不受 step-up 约束（C 端用户操作，不属管理员动作），但要求登录态
 * （{@code anyRequest().authenticated()}），归属由服务层按订单买家判定（非本人 404）。
 */
@RestController
@ConditionalOnProperty(name = "zhichi.payment.mock-enabled", havingValue = "true")
@RequestMapping("/api/v1/orders")
public class MockPaymentController {

    private final PaymentService paymentService;
    private final Identity identity;

    public MockPaymentController(PaymentService paymentService, Identity identity) {
        this.paymentService = paymentService;
        this.identity = identity;
    }

    @PostMapping("/{no}/mock-pay")
    public ApiResponse<PaymentResultVO> mockPay(@PathVariable String no) {
        return ApiResponse.ok(paymentService.mockPay(identity.id(), no));
    }
}
