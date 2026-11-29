package com.zhichi.zhichibackend.module.auth.vo;

import lombok.Getter;
import lombok.Setter;

/**
 * 绑定手机号结果（W6-2）。
 *
 * <p>只回"绑定结果 + 掩码"，<b>不回</b>手机号明文、不回 openid、不回任何 token：
 * 绑定不改变当前会话的登录凭证（换 token 会让用户在一次绑定后被踢出其它页面）。
 */
@Getter
@Setter
public class BindPhoneVO {

    /** 是否已绑定（本次成功或本来就绑的是这个号）。 */
    private boolean bound;

    /** 掩码手机号，如 {@code 138****0003}。 */
    private String phoneMask;

    /** 本次是否真的发生了写入（重复绑定同一号码时为 false）。 */
    private boolean changed;
}
