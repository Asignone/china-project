package com.zhichi.zhichibackend.module.auth.dto;

/**
 * 申请验证码请求。只认 phone；其它字段一律忽略。
 */
public record SmsCodeRequest(String phone) {
}
