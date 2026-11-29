package com.zhichi.zhichibackend.module.message.vo;

import lombok.Getter;
import lombok.Setter;

/**
 * 会话视图（W6-2 写接口返回）。
 *
 * <p>{@code id} 是字符串，与前端 {@code res.id} 直接可用（小程序 {@code http} 层不保证数字不丢精度）。
 * {@code reused=true} 表示命中已有会话（同店同买家 / 同标题客服会话），前端应直接进入该会话，
 * 而不是"新建成功"提示。
 */
@Getter
@Setter
public class ConversationVO {

    private String id;
    private String conversationType;
    private String title;
    private String shopId;
    private String orderId;
    private boolean reused;
    /** 若请求同时带了首条消息，这里回传落库后的消息（未带则为 null）。 */
    private MessageVO message;
}
