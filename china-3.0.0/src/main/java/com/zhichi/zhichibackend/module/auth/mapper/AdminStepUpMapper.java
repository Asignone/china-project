package com.zhichi.zhichibackend.module.auth.mapper;

import lombok.Data;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;

/**
 * 管理员二次验证会话读写（T0-6）。
 *
 * <p>表 {@code admin_step_up_session}（G0b 已建）。一个 {@code (user_id, jti)} 只允许一行
 * （{@code uk_user_jti} 兜底）；{@code jti} 取自当前 JWT，因此"换 token 即换会话"。
 *
 * <p>只做本任务需要的四条：插入、按 (user,jti) 查有效会话、撤销、按用户全量撤销。
 * 无删除方法——审计性数据不做物理删除，只用 {@code revoked_at} 标记失效。
 */
@Mapper
public interface AdminStepUpMapper {

    /** 插入一条 step-up 会话；主键回填到 {@code row.id}。 */
    int insert(AdminStepUpRow row);

    /**
     * 查当前 (user_id, jti) 的有效会话：未撤销 且 未过期。
     *
     * @return 无有效会话返回 null（拦截器据此报 403/40302）
     */
    AdminStepUpRow selectValid(@Param("userId") long userId, @Param("jti") String jti);

    /**
     * 撤销指定会话（登出场景）。只更新未撤销的行。
     *
     * @return 受影响行数；0 表示本无有效会话（幂等）
     */
    int revokeByUserAndJti(@Param("userId") long userId,
                           @Param("jti") String jti,
                           @Param("reason") String reason);

    /**
     * 按用户全量撤销（账号禁用 / 角色撤销）。
     *
     * @return 受影响行数
     */
    int revokeAllByUser(@Param("userId") long userId, @Param("reason") String reason);

    /** 行模型。 */
    @Data
    class AdminStepUpRow {
        private Long id;
        private Long userId;
        private String jti;
        private LocalDateTime verifiedAt;
        private LocalDateTime expiresAt;
        private LocalDateTime revokedAt;
        private String revokeReason;
        private String ip;
        private String ua;
    }
}
