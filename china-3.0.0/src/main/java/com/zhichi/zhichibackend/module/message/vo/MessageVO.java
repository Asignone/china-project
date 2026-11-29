package com.zhichi.zhichibackend.module.message.vo;

import lombok.Getter;
import lombok.Setter;

import java.time.LocalDateTime;

/**
 * 消息视图（W6-2 写接口返回）。
 *
 * <p>字段名与库列一一对应（{@code message.content} → {@code content}），
 * 不再另造 {@code text}：读接口尚未实装，这里是唯一的字段口径来源，
 * 两份命名一旦并存，前端迟早各取一半。
 */
@Getter
@Setter
public class MessageVO {

    private String id;
    private String conversationId;
    private String senderUserId;
    /** text / image / video / system */
    private String messageType;
    private String content;
    private String mediaKey;
    private LocalDateTime createdAt;

    /**
     * 是否本人发出（仅会话详情接口填充；写接口返回 null）。
     *
     * <p>为什么由服务端给：客户端只知道自己是不是成员，但要判断"这条是不是我发的"
     * 需要发送者 id 与自己的 id 比对；数字 id 在小程序里会丢精度，比对不可靠。
     * 服务端用 {@code long} 比对后给布尔值，客户端不再做 id 算术。
     */
    private Boolean mine;
}
