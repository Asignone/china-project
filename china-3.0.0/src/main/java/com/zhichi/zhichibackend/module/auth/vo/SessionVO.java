package com.zhichi.zhichibackend.module.auth.vo;

import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.Data;

/**
 * 会话查询响应（技术方案 V2.1.1 §11 / T12）。
 *
 * <p>小程序契约：{@code res.account} 作为当前登录账号（结构与登录接口的 {@code user/account} 同构），
 * {@code res.admin_verified} 标记是否完成管理员二次校验。
 *
 * <p>T0-6 起语义：{@code admin_verified} 由服务端按 {@code admin_step_up_session}
 * 实时计算（账号须为 admin 且当前 {@code (user_id, jti)} 的会话未过期未撤销）。
 * 客户端传入的任何标记都不参与判定。
 */
@Data
public class SessionVO {

    /** 与登录接口的 user/account 完全同构的 UserVM */
    private UserVM account;
    /**
     * 管理员二次校验标记：服务端实时状态，非 admin 恒 false。
     *
     * <p>JSON 字段名固定为契约里的 {@code admin_verified}（蛇形）。全局未开 snake_case 策略，
     * 若不加该注解，Jackson 会按 Java 字段名输出 {@code adminVerified}——G8 期间已实测到该偏差，
     * 本次以契约为准收敛到此一处映射；Java 内部字段名保持不变，避免波及 Service 调用方。
     */
    @JsonProperty("admin_verified")
    private Boolean adminVerified;
}
