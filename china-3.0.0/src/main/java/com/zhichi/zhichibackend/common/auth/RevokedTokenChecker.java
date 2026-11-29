package com.zhichi.zhichibackend.common.auth;

import com.zhichi.zhichibackend.module.auth.mapper.RevokedTokenMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * JWT 吊销判定（W6-0.2 / 方案 C1：单 token 精确吊销）。
 *
 * <p><b>职责边界</b>：只回答"这个 jti 是否已被吊销"，不做验签、不看 exp、不建上下文。
 * 调用方（{@link JwtAuthenticationFilter}）保证它只在<b>验签通过且未过期</b>之后被调用。
 *
 * <p><b>三态而不是布尔</b>：数据库不可用时既不能回答"已吊销"，也不能回答"未吊销"。
 * 返回 {@code false} 等于放行（安全漏洞），返回 {@code true} 等于把服务故障伪装成凭证失效
 * （客户端会强制重登，误导排障）。因此必须单独有 {@link Result#UNAVAILABLE}，
 * 由调用方映射成服务故障类错误。
 *
 * <p><b>不加缓存（刻意）</b>：
 * <ul>
 *   <li>负缓存（"未吊销"缓存 N 秒）会把吊销延迟到缓存过期，与"精确吊销"的定义直接冲突；</li>
 *   <li>正缓存（"已吊销"缓存）虽然安全，但收益极低——命中一次主键点查已经足够便宜；</li>
 *   <li>W6 阶段单实例、量级小，正确性优先。多实例时本表是共享状态，天然一致，无需 Redis。</li>
 * </ul>
 *
 * <p><b>与 step-up 的关系</b>：{@code admin_step_up_session.revoked_at} 撤销的是"管理员二次验证会话"，
 * 与登录凭证无关。本类<b>不读</b>该表，也不得被任何文档描述成 step-up 的替代。
 */
@Component
public class RevokedTokenChecker {

    private static final Logger log = LoggerFactory.getLogger(RevokedTokenChecker.class);

    /** 判定结果。三态缺一不可，见类注释。 */
    public enum Result {
        /** 黑名单无记录：按正常有效性处理（存量 token 兼容）。 */
        NOT_REVOKED,
        /** 已吊销；或凭证缺少 jti 无法判定（同样按不可用处理）。 */
        REVOKED,
        /** 查询失败：无法判定，调用方必须 fail-closed。 */
        UNAVAILABLE
    }

    private final RevokedTokenMapper mapper;

    public RevokedTokenChecker(RevokedTokenMapper mapper) {
        this.mapper = mapper;
    }

    /**
     * 判定该 jti 是否已吊销。
     *
     * @param jti JWT 的 jti claim；null/空白按 {@link Result#REVOKED} 处理
     *            （无 jti 的凭证无法参与吊销判定，属于"凭证不可用"，语义等价于 40102）
     */
    public Result check(String jti) {
        if (jti == null || jti.isBlank()) {
            log.warn("JWT 缺少 jti，无法判定吊销状态，按凭证不可用处理");
            return Result.REVOKED;
        }
        try {
            return mapper.countByJti(jti) > 0 ? Result.REVOKED : Result.NOT_REVOKED;
        } catch (RuntimeException e) {
            // 只记异常类型，不记 jti 之外的内容，也不记 token
            log.error("吊销状态查询失败（fail-closed，将拒绝受保护请求）: {}", e.getClass().getSimpleName());
            return Result.UNAVAILABLE;
        }
    }
}
