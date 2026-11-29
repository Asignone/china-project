package com.zhichi.zhichibackend.module.auth.vo;

import lombok.Data;

/**
 * 登录响应（技术方案 V2.1.1 §11）。
 *
 * <p>小程序契约：{@code res.token} 写入 Storage、{@code res.user} 作为全局用户态；
 * {@code res.account} 供会话相关逻辑使用（与 user 同构，避免两套结构）；
 * {@code res.isNew} 用于区分「注册」与「登录」提示。
 */
@Data
public class LoginVO {

    private String token;
    /** 固定 Bearer */
    private String tokenType;
    /** 有效期秒数，取 zhichi.auth.jwt.ttl */
    private long expiresIn;
    /** 本次是否新建账号（用包装类型：基本类型 boolean 会被 Jackson 序列化成 "new"） */
    private Boolean isNew;
    private UserVM user;
    /** 与 user 同构；后续 /auth/session 复用同一结构 */
    private UserVM account;
}
