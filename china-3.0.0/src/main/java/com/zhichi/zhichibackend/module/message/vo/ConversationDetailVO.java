package com.zhichi.zhichibackend.module.message.vo;

import lombok.Getter;
import lombok.Setter;

import java.util.List;

/**
 * 会话详情（{@code GET /api/v1/conversations/{id}}）。
 *
 * <p>摘要字段与 {@link ConversationSummaryVO} 完全同名同义——列表点击进详情时，
 * 前端可以只替换 {@code messages} 而不用重新映射字段（两套字段是历史 bug 高发点）。
 *
 * <p>{@code messages} 按时间正序（最早在上），与聊天页面"滚到底部看最新"一致；
 * 服务端只返回最近 {@code limit} 条（默认 50，最多 200），不做全量拉取。
 */
@Getter
@Setter
public class ConversationDetailVO {

    private String id;
    private String type;
    private String title;
    private String shopId;
    private String shopName;
    private String orderId;
    private String orderNo;
    private String memberRole;
    private int unreadCount;
    private String updatedAt;
    private List<MessageVO> messages;
}
