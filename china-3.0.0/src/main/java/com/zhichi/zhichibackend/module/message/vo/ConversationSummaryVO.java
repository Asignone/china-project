package com.zhichi.zhichibackend.module.message.vo;

import lombok.Getter;
import lombok.Setter;

/**
 * 会话摘要（{@code GET /api/v1/conversations} 的返回元素）。
 *
 * <p><b>为什么未读数由服务端算</b>：未读 = 该会话中"别人发的、且晚于我的 last_read_at"的消息数。
 * 这个判断依赖 {@code conversation_member.last_read_at}，前端拿不到别人的发送时间线，
 * 自己算必然偏差；因此列表接口直接给结果，前端只负责展示。
 *
 * <p><b>字段口径</b>：
 * <ul>
 *   <li>{@code id} / {@code shopId} / {@code orderId} 用字符串：小程序不保证 long 精度；</li>
 *   <li>{@code type} 恒为 {@code consult}（当前只有咨询会话；系统通知另走公告，不混进会话）；</li>
 *   <li>{@code lastText} 是最后一条未撤回消息的正文，供列表预览；</li>
 *   <li>{@code shopName} 为 null 表示平台客服会话（无归属店铺）。</li>
 * </ul>
 */
@Getter
@Setter
public class ConversationSummaryVO {

    private String id;
    private String type;
    private String title;
    private String shopId;
    private String shopName;
    private String orderId;
    private String orderNo;
    /** 我在该会话中的角色：buyer / seller。 */
    private String memberRole;
    private int unreadCount;
    private String lastText;
    private String updatedAt;
}
