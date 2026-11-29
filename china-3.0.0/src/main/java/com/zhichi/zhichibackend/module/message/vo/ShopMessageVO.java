package com.zhichi.zhichibackend.module.message.vo;

import lombok.Getter;
import lombok.Setter;

/**
 * 店铺留言板条目（{@code GET /api/v1/shops/{sid}/messages}）。
 *
 * <p><b>与消息对象的区别</b>：留言板是"店铺公开区"，任何人可见，因此必须带发送者昵称；
 * 会话内的消息不返回昵称（会话成员固定，昵称无意义且会泄露他人资料）。
 *
 * <p>{@code senderUserNo} 的用途只有一个：前端判断"这条是不是我发的"。
 * 小程序本地只保存 {@code user_no}，没有数字 id，因此这里额外给出 user_no，
 * 让前端不必再为比对而反查用户接口。
 */
@Getter
@Setter
public class ShopMessageVO {

    private String id;
    private String conversationId;
    private String senderUserId;
    private String senderUserNo;
    private String senderNickname;
    /** buyer / seller（卖家 = 该店铺的 owner/manager 成员）。 */
    private String senderRole;
    private String messageType;
    private String content;
    private String mediaKey;
    private String createdAt;
}
