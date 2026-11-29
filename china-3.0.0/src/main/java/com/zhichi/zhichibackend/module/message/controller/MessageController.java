package com.zhichi.zhichibackend.module.message.controller;

import com.zhichi.zhichibackend.common.api.ApiResponse;
import com.zhichi.zhichibackend.common.auth.Identity;
import com.zhichi.zhichibackend.module.message.service.MessageService;
import com.zhichi.zhichibackend.module.message.vo.ConversationDetailVO;
import com.zhichi.zhichibackend.module.message.vo.ConversationSummaryVO;
import com.zhichi.zhichibackend.module.message.vo.ConversationVO;
import com.zhichi.zhichibackend.module.message.vo.MessageVO;
import com.zhichi.zhichibackend.module.message.vo.ShopMessageVO;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/**
 * 会话与消息（读写全部实装）。
 *
 * <pre>
 * GET  /api/v1/conversations                  我的会话列表（含未读数与最后一条预览）
 * POST /api/v1/conversations                  {shop_id?, order_id?, title|name, text?}  建/复用会话
 * GET  /api/v1/conversations/{id}             会话详情（最近 50 条，时间正序）
 * POST /api/v1/conversations/{id}/messages    {text} 或 {message_type, media_key}      发消息
 * POST /api/v1/conversations/{id}/read                                                已读
 * GET  /api/v1/shops/{sid}/messages?limit=20  店铺留言板（公开只读，带发送者昵称）
 * POST /api/v1/shops/{sid}/messages           {text}                                  店铺留言
 * </pre>
 *
 * <p><b>权限</b>：除店铺留言板外都要求登录态。会话归属一律由
 * {@code conversation_member} 判定，非成员返回 404（不确认会话是否存在）。
 * 店铺留言板公开可读，是因为店铺页在未登录时也要能看到留言区；发留言仍需登录。
 *
 * <p><b>读接口复用写接口的 VO</b>：消息对象只有 {@link MessageVO} 一种字段口径，
 * 不再为读接口另造 {@code text/from} 之类的展示字段。
 */
@RestController
@RequestMapping("/api/v1")
public class MessageController {

    private final MessageService messageService;
    private final Identity identity;

    public MessageController(MessageService messageService, Identity identity) {
        this.messageService = messageService;
        this.identity = identity;
    }

    @GetMapping("/conversations")
    public ApiResponse<List<ConversationSummaryVO>> conversations() {
        return ApiResponse.ok(messageService.listConversations(identity.id()));
    }

    @PostMapping("/conversations")
    public ApiResponse<ConversationVO> createConversation(@RequestBody(required = false) Map<String, Object> body) {
        return ApiResponse.ok(messageService.createConversation(identity.id(), body));
    }

    @GetMapping("/conversations/{id}")
    public ApiResponse<ConversationDetailVO> conversation(@PathVariable String id) {
        return ApiResponse.ok(messageService.conversationDetail(identity.id(), id));
    }

    @PostMapping("/conversations/{id}/messages")
    public ApiResponse<MessageVO> send(@PathVariable String id,
                                       @RequestBody(required = false) Map<String, Object> body) {
        return ApiResponse.ok(messageService.send(identity.id(), id, body));
    }

    @PostMapping("/conversations/{id}/read")
    public ApiResponse<Boolean> markRead(@PathVariable String id) {
        messageService.markRead(identity.id(), id);
        return ApiResponse.ok(Boolean.TRUE);
    }

    /** 店铺留言板（店铺页公开区，发留言需登录） */
    @GetMapping("/shops/{sid}/messages")
    public ApiResponse<List<ShopMessageVO>> shopMessages(@PathVariable String sid,
                                                        @RequestParam(required = false) String limit) {
        return ApiResponse.ok(messageService.shopBoard(sid, parseLimit(limit)));
    }

    /** 非法 limit 按默认条数处理：读接口不因参数瑕疵 400。 */
    private static int parseLimit(String raw) {
        if (raw == null || raw.isBlank()) {
            return 0;
        }
        try {
            return Integer.parseInt(raw.trim());
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    @PostMapping("/shops/{sid}/messages")
    public ApiResponse<MessageVO> addShopMessage(@PathVariable String sid,
                                                 @RequestBody(required = false) Map<String, Object> body) {
        return ApiResponse.ok(messageService.leaveShopMessage(identity.id(), sid, body));
    }
}
