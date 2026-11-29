package com.zhichi.zhichibackend.module.auth.dto;

/**
 * 手机号登录请求。
 *
 * <p><b>只有 phone 与 code 生效</b>。小程序会额外传 {@code extra}（见 account.repository.js），
 * 方案 §11 明确忽略；本 DTO 故意不声明任何角色/身份字段，从结构上杜绝"前端决定角色"。
 */
public record LoginRequest(String phone, String code) {
}
