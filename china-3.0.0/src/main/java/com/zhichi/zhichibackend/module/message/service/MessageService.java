package com.zhichi.zhichibackend.module.message.service;

import com.zhichi.zhichibackend.common.exception.BizException;
import com.zhichi.zhichibackend.common.exception.ErrorCode;
import com.zhichi.zhichibackend.module.message.mapper.MessageMapper;
import com.zhichi.zhichibackend.module.message.vo.ConversationDetailVO;
import com.zhichi.zhichibackend.module.message.vo.ConversationSummaryVO;
import com.zhichi.zhichibackend.module.message.vo.ConversationVO;
import com.zhichi.zhichibackend.module.message.vo.MessageVO;
import com.zhichi.zhichibackend.module.message.vo.ShopMessageVO;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 会话与消息写服务（W6-2）。
 *
 * <p><b>归属判定只有一条路径</b>：{@code conversation_member}。
 * 会话不对外暴露"成员列表"，也不根据 shop_id 反推谁有权限——发消息者必须是成员，
 * 否则 404（不确认会话是否存在）。匠人侧回复在本批<b>不做</b>（读接口与商家会话列表属 W6-7），
 * 因此这里只写买家侧入口。
 *
 * <p><b>频控</b>：同一人在同一会话内 60 秒最多 {@value #MAX_PER_MINUTE} 条，且两条之间至少
 * {@value #MIN_INTERVAL_SECONDS} 秒。频控放服务端而不是只靠前端按钮禁用：
 * 按钮可以被重放请求绕过。超限返回 {@code 429/42901}（普通业务频控码），
 * 不复用 {@code 40006}（那条只用于验证码签发，混用会让告警口径失真）。
 *
 * <p><b>内容规则</b>：文本 ≤ {@value #CONTENT_MAX} 字符（与 {@code message.content} 列宽一致）；
 * 图片/视频消息必须带 {@code media_key}（≤ {@value #MEDIA_KEY_MAX}）。空消息一律 400。
 */
@Service
public class MessageService {

    private static final Logger log = LoggerFactory.getLogger(MessageService.class);

    static final int CONTENT_MAX = 2048;
    static final int MEDIA_KEY_MAX = 512;
    static final int TITLE_MAX = 128;
    static final int MAX_PER_MINUTE = 20;
    static final int MIN_INTERVAL_SECONDS = 1;
    private static final int RATE_WINDOW_SECONDS = 60;

    /** 会话列表默认条数（够用且不会把页面拖慢；不做分页，会话数量级远小于消息）。 */
    private static final int DEFAULT_CONVERSATION_LIMIT = 50;

    /** 详情默认返回的最近消息条数。 */
    private static final int DEFAULT_MESSAGE_LIMIT = 50;

    /** 店铺留言板默认条数。 */
    private static final int DEFAULT_BOARD_LIMIT = 20;

    private static final String TYPE_CONSULT = "consult";
    private static final String ROLE_BUYER = "buyer";

    /** 用户可写入的消息类型（system 只能由服务端产生，不允许客户端指定）。 */
    private static final Set<String> ALLOWED_MESSAGE_TYPES = Set.of("text", "image", "video");

    /** 旧客户端会带这些"展示用"字段（{@code from/user/at/mine}），收到即忽略：它们不参与任何判定。 */
    private static final Set<String> IGNORED_LEGACY_KEYS = Set.of("from", "user", "at", "mine");

    private static final Set<String> CONVERSATION_KEYS = Set.of("shop_id", "order_id", "title", "name", "text");

    private final MessageMapper mapper;

    public MessageService(MessageMapper mapper) {
        this.mapper = mapper;
    }

    /* ============================================================
     * 1. 建会话
     * ============================================================ */

    @Transactional
    public ConversationVO createConversation(long userId, Map<String, Object> body) {
        rejectUnknownKeys(body, CONVERSATION_KEYS);

        String title = firstNonBlank(str(body, "title"), str(body, "name"));
        if (title != null && title.length() > TITLE_MAX) {
            throw BizException.invalidParam("会话名称不能超过 " + TITLE_MAX + " 个字符");
        }
        String firstText = str(body, "text");

        Long shopId = null;
        String shopIdRaw = str(body, "shop_id");
        if (shopIdRaw != null) {
            shopId = resolveShop(shopIdRaw).getId();
        }
        Long orderId = null;
        String orderIdRaw = str(body, "order_id");
        if (orderIdRaw != null) {
            long parsed = parseLong(orderIdRaw, "order_id");
            if (mapper.selectBuyerOrderId(parsed, userId) == null) {
                throw BizException.notFound("订单");
            }
            orderId = parsed;
        }

        Long existing = shopId != null
                ? mapper.selectConsultConversationId(userId, shopId)
                : mapper.selectPlatformConversationId(userId, title == null ? "咨询" : title);

        ConversationVO vo = new ConversationVO();
        if (existing != null) {
            MessageMapper.ConversationRow row = mapper.selectConversation(existing);
            mapper.insertMemberIgnore(existing, userId, ROLE_BUYER);
            vo.setReused(true);
            fill(vo, row);
            if (firstText != null) {
                vo.setMessage(send(userId, String.valueOf(existing), Map.of("text", firstText)));
            }
            return vo;
        }

        MessageMapper.ConversationRow row = new MessageMapper.ConversationRow();
        row.setConversationType(TYPE_CONSULT);
        row.setShopId(shopId);
        row.setOrderId(orderId);
        row.setTitle(title == null ? "咨询" : title);
        mapper.insertConversation(row);
        mapper.insertMemberIgnore(row.getId(), userId, ROLE_BUYER);

        vo.setReused(false);
        fill(vo, row);
        if (firstText != null) {
            vo.setMessage(send(userId, String.valueOf(row.getId()), Map.of("text", firstText)));
        }
        log.info("会话创建 userId={} conversationId={} shopId={} orderId={} reused=false",
                userId, row.getId(), shopId, orderId);
        return vo;
    }

    /* ============================================================
     * 2. 发消息
     * ============================================================ */

    @Transactional
    public MessageVO send(long userId, String rawConversationId, Map<String, Object> body) {
        long conversationId = parseLong(rawConversationId, "会话");
        requireMember(conversationId, userId);

        Set<String> allowed = Set.of("text", "message_type", "media_key");
        rejectUnknownKeys(body, allowed);

        String type = str(body, "message_type");
        type = type == null ? "text" : type.trim().toLowerCase();
        if (!ALLOWED_MESSAGE_TYPES.contains(type)) {
            throw BizException.invalidParam("不支持的消息类型：" + type);
        }
        String content = str(body, "text");
        String mediaKey = str(body, "media_key");

        if ("text".equals(type)) {
            if (content == null) {
                throw BizException.invalidParam("消息内容不能为空");
            }
            if (content.length() > CONTENT_MAX) {
                throw new BizException(ErrorCode.INVALID_PARAM,
                        "消息内容不能超过 " + CONTENT_MAX + " 个字符");
            }
            mediaKey = "";
        } else {
            if (mediaKey == null) {
                throw BizException.invalidParam("图片/视频消息必须携带 media_key");
            }
            if (mediaKey.length() > MEDIA_KEY_MAX) {
                throw new BizException(ErrorCode.INVALID_PARAM, "media_key 过长");
            }
            content = content == null ? "" : content;
        }

        enforceRateLimit(conversationId, userId);

        mapper.insertMessage(conversationId, userId, type, content, mediaKey);
        MessageMapper.MessageRow inserted = mapper.selectMessage(lastInsertedId(conversationId, userId));
        mapper.touchConversation(conversationId);
        return toVO(inserted);
    }

    /* ============================================================
     * 3. 已读
     * ============================================================ */

    @Transactional
    public void markRead(long userId, String rawConversationId) {
        long conversationId = parseLong(rawConversationId, "会话");
        requireMember(conversationId, userId);
        mapper.updateLastRead(conversationId, userId);
    }

    /* ============================================================
     * 4. 店铺留言（= 建/复用咨询会话 + 首条消息）
     * ============================================================ */

    @Transactional
    public MessageVO leaveShopMessage(long userId, String rawSid, Map<String, Object> body) {
        MessageMapper.ShopRef shop = resolveShop(rawSid);
        rejectUnknownKeys(body, Set.of("text"));

        String content = str(body, "text");
        if (content == null) {
            throw BizException.invalidParam("留言内容不能为空");
        }
        if (content.length() > CONTENT_MAX) {
            throw new BizException(ErrorCode.INVALID_PARAM,
                    "留言内容不能超过 " + CONTENT_MAX + " 个字符");
        }

        Long conversationId = mapper.selectConsultConversationId(userId, shop.getId());
        if (conversationId == null) {
            MessageMapper.ConversationRow row = new MessageMapper.ConversationRow();
            row.setConversationType(TYPE_CONSULT);
            row.setShopId(shop.getId());
            row.setTitle(shop.getName() == null ? "店铺咨询" : shop.getName());
            mapper.insertConversation(row);
            conversationId = row.getId();
            mapper.insertMemberIgnore(conversationId, userId, ROLE_BUYER);
        } else {
            mapper.insertMemberIgnore(conversationId, userId, ROLE_BUYER);
        }

        enforceRateLimit(conversationId, userId);
        mapper.insertMessage(conversationId, userId, "text", content, "");
        MessageMapper.MessageRow inserted = mapper.selectMessage(lastInsertedId(conversationId, userId));
        mapper.touchConversation(conversationId);
        log.info("店铺留言 userId={} shopNo={} conversationId={}", userId, shop.getShopNo(), conversationId);
        return toVO(inserted);
    }

    /* ============================================================
     * 1.5 读（列表 / 详情 / 店铺留言板）
     * ============================================================ */

    /**
     * 我的会话列表。
     *
     * <p>只返回 {@code conversation_member} 里有我的会话——不按 shop_id 反推，
     * 因此匠人看不到其他店铺的会话，顾客也看不到别人的会话。
     * 未读数与最后一条预览都由 SQL 一次算出，不做 N+1。
     */
    public List<ConversationSummaryVO> listConversations(long userId) {
        List<MessageMapper.ConversationSummaryRow> rows =
                mapper.selectSummaries(userId, DEFAULT_CONVERSATION_LIMIT);
        List<ConversationSummaryVO> result = new ArrayList<>(rows.size());
        for (MessageMapper.ConversationSummaryRow row : rows) {
            ConversationSummaryVO vo = new ConversationSummaryVO();
            vo.setId(String.valueOf(row.getId()));
            vo.setType(row.getConversationType());
            vo.setTitle(row.getTitle() == null ? "" : row.getTitle());
            vo.setShopId(row.getShopId() == null ? null : String.valueOf(row.getShopId()));
            vo.setShopName(row.getShopName());
            vo.setOrderId(row.getOrderId() == null ? null : String.valueOf(row.getOrderId()));
            vo.setOrderNo(row.getOrderNo());
            vo.setMemberRole(row.getMemberRole());
            vo.setUnreadCount(row.getUnreadCount() == null ? 0 : row.getUnreadCount());
            vo.setLastText(row.getLastText() == null ? "" : row.getLastText());
            vo.setUpdatedAt(row.getUpdatedAt() == null ? null : row.getUpdatedAt().toString());
            result.add(vo);
        }
        return result;
    }

    /**
     * 会话详情（含最近消息）。
     *
     * <p>非成员一律 404——与发消息、已读使用同一套归属判定（{@link #requireMember}）。
     * 消息按时间正序返回，前端可以直接顺序渲染。
     */
    public ConversationDetailVO conversationDetail(long userId, String rawId) {
        long conversationId = parseLong(rawId, "会话");
        requireMember(conversationId, userId);

        MessageMapper.ConversationSummaryRow row = mapper.selectSummary(conversationId, userId);
        if (row == null) {
            // requireMember 已确认存在且是成员，走到这里说明投影条件不接受（理论上不会发生）
            throw BizException.notFound("会话");
        }

        ConversationDetailVO vo = new ConversationDetailVO();
        vo.setId(String.valueOf(row.getId()));
        vo.setType(row.getConversationType());
        vo.setTitle(row.getTitle() == null ? "" : row.getTitle());
        vo.setShopId(row.getShopId() == null ? null : String.valueOf(row.getShopId()));
        vo.setShopName(row.getShopName());
        vo.setOrderId(row.getOrderId() == null ? null : String.valueOf(row.getOrderId()));
        vo.setOrderNo(row.getOrderNo());
        vo.setMemberRole(row.getMemberRole());
        vo.setUnreadCount(row.getUnreadCount() == null ? 0 : row.getUnreadCount());
        vo.setUpdatedAt(row.getUpdatedAt() == null ? null : row.getUpdatedAt().toString());

        List<MessageVO> messages = new ArrayList<>();
        for (MessageMapper.MessageRow msg : mapper.selectRecentMessages(conversationId, DEFAULT_MESSAGE_LIMIT)) {
            MessageVO mv = toVO(msg);
            mv.setMine(msg.getSenderUserId() != null && msg.getSenderUserId() == userId);
            messages.add(mv);
        }
        vo.setMessages(messages);
        return vo;
    }

    /**
     * 店铺留言板（公开只读）。
     *
     * <p>不要求登录：店铺页的留言区在未登录时也要能看（发留言才需要登录）。
     * 只返回该店铺咨询会话里的消息，<b>不返回其他店铺</b>的消息。
     *
     * @param rawSid 店铺主键或 shop_no；店铺不存在/非 active → 404
     * @param limit  最多返回条数（夹在 1–100）
     */
    public List<ShopMessageVO> shopBoard(String rawSid, int limit) {
        MessageMapper.ShopRef shop = resolveShop(rawSid);
        int safeLimit = Math.min(100, Math.max(1, limit <= 0 ? DEFAULT_BOARD_LIMIT : limit));

        List<ShopMessageVO> result = new ArrayList<>();
        for (MessageMapper.ShopBoardRow row : mapper.selectShopBoardMessages(shop.getId(), safeLimit)) {
            ShopMessageVO vo = new ShopMessageVO();
            vo.setId(String.valueOf(row.getId()));
            vo.setConversationId(String.valueOf(row.getConversationId()));
            vo.setSenderUserId(String.valueOf(row.getSenderUserId()));
            vo.setSenderUserNo(row.getSenderUserNo());
            vo.setSenderNickname(row.getSenderNickname() == null ? "" : row.getSenderNickname());
            vo.setSenderRole(row.getSenderRole() == null ? "buyer" : row.getSenderRole());
            vo.setMessageType(row.getMessageType());
            vo.setContent(row.getContent() == null ? "" : row.getContent());
            vo.setMediaKey(row.getMediaKey() == null ? "" : row.getMediaKey());
            vo.setCreatedAt(row.getCreatedAt() == null ? null : row.getCreatedAt().toString());
            result.add(vo);
        }
        return result;
    }

    /* ============================================================
     * 内部
     * ============================================================ */

    /**
     * 取刚插入的消息 id。
     *
     * <p>不用 {@code useGeneratedKeys} 回填到参数字段，是因为插入语句的参数是散列值而不是对象；
     * 这里用"该会话该发送人最新一条"回读，语义等价且不引入额外状态。
     * 同一人同一毫秒内并发插入两条时，取到的是其中一条——两条内容相同、id 相邻，
     * 对调用方不产生可观察的错误（下一条消息仍按新 id 写入）。
     */
    private long lastInsertedId(long conversationId, long senderUserId) {
        Long id = mapper.selectLatestOwnMessageId(conversationId, senderUserId);
        if (id == null) {
            throw new BizException(ErrorCode.INTERNAL_ERROR);
        }
        return id;
    }

    private void enforceRateLimit(long conversationId, long userId) {
        int recent = mapper.countRecentOwnMessages(conversationId, userId, RATE_WINDOW_SECONDS);
        if (recent >= MAX_PER_MINUTE) {
            throw new BizException(ErrorCode.RATE_LIMITED,
                    "发送过于频繁（每分钟最多 " + MAX_PER_MINUTE + " 条），请稍后再试");
        }
        LocalDateTime last = mapper.selectLastOwnMessageAt(conversationId, userId);
        if (last != null) {
            long gapMillis = Duration.between(last, LocalDateTime.now()).toMillis();
            if (gapMillis >= 0 && gapMillis < MIN_INTERVAL_SECONDS * 1000L) {
                throw new BizException(ErrorCode.RATE_LIMITED, "发送过于频繁，请稍后再试");
            }
        }
    }

    private void requireMember(long conversationId, long userId) {
        if (mapper.selectConversation(conversationId) == null) {
            throw BizException.notFound("会话");
        }
        if (mapper.selectMember(conversationId, userId) == null) {
            throw BizException.notFound("会话");
        }
    }

    /** 店铺解析（shop_no 或主键）；不存在 / 非 active / 已删 → 404。 */
    private MessageMapper.ShopRef resolveShop(String raw) {
        MessageMapper.ShopRef shop;
        if (raw.matches("\\d+")) {
            shop = mapper.selectShopById(Long.parseLong(raw));
        } else {
            shop = mapper.selectShopByNo(raw);
        }
        if (shop == null
                || shop.getDeletedAt() != null
                || !"active".equalsIgnoreCase(shop.getStatus())) {
            throw BizException.notFound("店铺");
        }
        return shop;
    }

    private static void rejectUnknownKeys(Map<String, Object> body, Set<String> allowed) {
        if (body == null) {
            return;
        }
        for (String key : body.keySet()) {
            if (!allowed.contains(key) && !IGNORED_LEGACY_KEYS.contains(key)) {
                throw BizException.invalidParam("不支持的字段：" + key);
            }
        }
    }

    private static void fill(ConversationVO vo, MessageMapper.ConversationRow row) {
        vo.setId(String.valueOf(row.getId()));
        vo.setConversationType(row.getConversationType());
        vo.setTitle(row.getTitle());
        vo.setShopId(row.getShopId() == null ? null : String.valueOf(row.getShopId()));
        vo.setOrderId(row.getOrderId() == null ? null : String.valueOf(row.getOrderId()));
    }

    private static MessageVO toVO(MessageMapper.MessageRow row) {
        MessageVO vo = new MessageVO();
        vo.setId(String.valueOf(row.getId()));
        vo.setConversationId(String.valueOf(row.getConversationId()));
        vo.setSenderUserId(String.valueOf(row.getSenderUserId()));
        vo.setMessageType(row.getMessageType());
        vo.setContent(row.getContent() == null ? "" : row.getContent());
        vo.setMediaKey(row.getMediaKey() == null ? "" : row.getMediaKey());
        vo.setCreatedAt(row.getCreatedAt());
        return vo;
    }

    private static long parseLong(String raw, String label) {
        if (raw == null || !raw.matches("\\d{1,19}")) {
            throw BizException.notFound(label);
        }
        return Long.parseLong(raw);
    }

    private static String str(Map<String, Object> body, String key) {
        if (body == null) {
            return null;
        }
        Object value = body.get(key);
        if (value == null) {
            return null;
        }
        String s = String.valueOf(value).trim();
        return s.isEmpty() ? null : s;
    }

    private static String firstNonBlank(String a, String b) {
        return a != null ? a : b;
    }
}
