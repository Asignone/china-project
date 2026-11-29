package com.zhichi.zhichibackend.config;

import com.zhichi.zhichibackend.common.auth.AdminStepUpInterceptor;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.web.servlet.HandlerInterceptor;

import java.util.Locale;
import java.util.Set;

/**
 * 只对"写方法"生效的 step-up 拦截器（W6-3）。
 *
 * <p><b>为什么需要它</b>：Spring MVC 的拦截器按<b>路径</b>注册，不看 HTTP 方法。
 * 券模板的读写共用同一批路径（{@code /coupons/templates}、{@code /coupons/templates/{id}}），
 * 若整段路径都挂 step-up，则 C 端"看看有哪些券可领"的 GET 也会被要求管理员二次验证（40302）。
 * 反过来若完全不挂，模板写就成了任何登录用户可用的发券入口（审计 G-01 的缺口）。
 *
 * <p><b>做法</b>：把 {@link AdminStepUpInterceptor} 包一层，只在
 * {@code POST/PUT/PATCH/DELETE} 时委托给它；GET/HEAD/OPTIONS 直接放行。
 * 五步校验逻辑仍然只有一份实现，避免"两套 step-up 判定慢慢漂移"。
 *
 * <p><b>边界</b>：本类不改变任何判定规则，也不读请求参数——它只回答"这次要不要验"。
 * 是否属于"写方法"由方法名决定，不看请求体（{@code POST} 用于查询的接口在本项目不存在）。
 */
public class MutatingOnlyStepUpInterceptor implements HandlerInterceptor {

    /** 需要 step-up 的方法集合；其余（GET/HEAD/OPTIONS）直接放行。 */
    private static final Set<String> MUTATING_METHODS = Set.of("POST", "PUT", "PATCH", "DELETE");

    private final AdminStepUpInterceptor delegate;

    public MutatingOnlyStepUpInterceptor(AdminStepUpInterceptor delegate) {
        this.delegate = delegate;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        if (!requiresStepUp(request.getMethod())) {
            return true;
        }
        return delegate.preHandle(request, response, handler);
    }

    /** 供单测直接断言（不构造 Servlet 上下文）。 */
    public static boolean requiresStepUp(String method) {
        return method != null && MUTATING_METHODS.contains(method.toUpperCase(Locale.ROOT));
    }
}
