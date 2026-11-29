package com.zhichi.zhichibackend.module.auth.vo;

import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.Data;

/**
 * 验证码申请响应。
 *
 * <p>{@code devCode} 是<b>开发专用回显</b>，W5 Stage 1 起规则收紧为：
 * 只有「非 prod」且「短信通道未真实送达（Mock）」或「开发固定码通道」时才出现；
 * 生产环境该字段<b>整个不序列化</b>（{@link JsonInclude.Include#NON_NULL}），
 * 而不是输出一个 {@code null} —— 后者会让契约里长期挂着一个"看起来存在"的字段，
 * 也容易被前端误读为"有时会有码"。
 *
 * <p>注意全局 Jackson 配置是 {@code default-property-inclusion=always}，
 * 这里必须用字段级注解覆盖，否则 {@code devCode: null} 仍会出现在生产响应里。
 */
@Data
public class SmsCodeVO {

    @JsonInclude(JsonInclude.Include.NON_NULL)
    private String devCode;

    /** 有效期秒数（方案 §7.1 固定 300） */
    private int ttl;
}
