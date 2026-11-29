package com.zhichi.zhichibackend.module.auth.mapper;

import lombok.Data;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;

/**
 * 已吊销 JWT（jti 黑名单）读写（W6-0.2 / 方案 C1）。
 *
 * <p>表 {@code revoked_token}（V5 迁移，**未执行**）。语义边界必须记清：
 * <ul>
 *   <li><b>主键就是 jti</b>，一行 = 一个被吊销的 token；不存 token 本体；</li>
 *   <li><b>只做单 token 吊销</b>。本表无法表达"吊销某用户全部 token"——
 *       系统没有签发登记，无法枚举 jti（见 W6-0.2 报告 G-A1）；</li>
 *   <li><b>与 {@code admin_step_up_session} 无关</b>：那边撤销的是"管理员二次验证会话"，
 *       这边吊销的是"登录凭证"；两者不得互相替代。</li>
 * </ul>
 *
 * <p>只有两条方法：写入（幂等）与命中计数。清理不在这里——过期行由
 * {@code scripts/cleanup-revoked-token.mjs} 在请求路径之外删除，避免应用承担调度职责。
 */
@Mapper
public interface RevokedTokenMapper {

    /**
     * 写入一条吊销记录。
     *
     * <p><b>幂等</b>：靠 {@code ON DUPLICATE KEY UPDATE jti = jti}（显式空操作）。
     * 重复登出同一个 jti 不会 500、不会改写入时间、不会重复计数。
     *
     * @return 1 新增 / 0 命中重复（MySQL 对无变化的 ODKU 返回 0）
     */
    int insert(RevokedTokenRow row);

    /**
     * 统计该 jti 的吊销记录数（主键点查）。
     *
     * <p>用 {@code COUNT(*)} 而不是 {@code SELECT 1 ... LIMIT 1}：MyBatis 侧结果类型统一为 int，
     * 且主键点查两者代价相同。调用方只关心 {@code > 0}。
     *
     * @return 0 = 未吊销；>0 = 已吊销
     */
    int countByJti(@Param("jti") String jti);

    /** 行模型。字段与 V5 迁移一一对应。 */
    @Data
    class RevokedTokenRow {
        /** JWT 唯一标识，主键。 */
        private String jti;
        /** 所属账号。 */
        private Long userId;
        /** token 自身到期时间（决定何时可清理）。 */
        private LocalDateTime expiresAt;
        /** logout / disabled / role_revoked / password_reset / device_lost。 */
        private String reason;
        /** 管理员代吊销时的操作人；自助登出为 null。 */
        private Long revokedBy;
    }
}
