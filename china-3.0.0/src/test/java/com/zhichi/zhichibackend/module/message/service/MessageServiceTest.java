package com.zhichi.zhichibackend.module.message.service;

import com.zhichi.zhichibackend.common.exception.BizException;
import com.zhichi.zhichibackend.common.exception.ErrorCode;
import com.zhichi.zhichibackend.module.message.mapper.MessageMapper;
import com.zhichi.zhichibackend.module.message.vo.ConversationVO;
import com.zhichi.zhichibackend.module.message.vo.MessageVO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 会话与消息写入规则（W6-2）。
 *
 * <p>内存 mapper 复现"成员归属 / 会话复用 / 频控 / 内容长度"四类语义，覆盖验收里最容易漏的负向路径：
 * 非成员发消息与已读都是 404（不是 403），超长内容 400，连发触发 429。
 */
class MessageServiceTest {

    private static final long BUYER = 601L;
    private static final long STRANGER = 602L;
    private static final long SHOP_ID = 11L;
    private static final String SHOP_NO = "S000011";

    private FakeMessageMapper mapper;
    private MessageService service;

    @BeforeEach
    void setUp() {
        mapper = new FakeMessageMapper();
        service = new MessageService(mapper);
    }

    @Test
    @DisplayName("建会话：首次创建，同店同买家第二次复用")
    void createAndReuse() {
        ConversationVO first = service.createConversation(BUYER, Map.of("shop_id", SHOP_NO, "name", "青瓷小铺"));
        assertThat(first.isReused()).isFalse();
        assertThat(first.getTitle()).isEqualTo("青瓷小铺");

        ConversationVO second = service.createConversation(BUYER, Map.of("shop_id", SHOP_NO));
        assertThat(second.isReused()).isTrue();
        assertThat(second.getId()).isEqualTo(first.getId());
        assertThat(mapper.conversations).hasSize(1);
    }

    @Test
    @DisplayName("建会话：店铺不存在 / 非 active → 404")
    void unknownShopIs404() {
        assertThatThrownBy(() -> service.createConversation(BUYER, Map.of("shop_id", "S999999")))
                .isInstanceOf(BizException.class)
                .extracting(e -> ((BizException) e).getErrorCode())
                .isEqualTo(ErrorCode.NOT_FOUND);

        mapper.shopStatus = "suspended";
        assertThatThrownBy(() -> service.createConversation(BUYER, Map.of("shop_id", SHOP_NO)))
                .isInstanceOf(BizException.class)
                .extracting(e -> ((BizException) e).getErrorCode())
                .isEqualTo(ErrorCode.NOT_FOUND);
    }

    @Test
    @DisplayName("建会话：别人的订单不能挂会话 → 404")
    void foreignOrderIs404() {
        mapper.ownedOrderId = 7001L;
        assertThatThrownBy(() -> service.createConversation(BUYER, Map.of("order_id", "7002")))
                .isInstanceOf(BizException.class)
                .extracting(e -> ((BizException) e).getErrorCode())
                .isEqualTo(ErrorCode.NOT_FOUND);

        ConversationVO vo = service.createConversation(BUYER, Map.of("order_id", "7001"));
        assertThat(vo.getOrderId()).isEqualTo("7001");
    }

    @Test
    @DisplayName("发消息：非成员 404（不是 403，不确认会话存在）")
    void strangerCannotSend() {
        ConversationVO vo = service.createConversation(BUYER, Map.of("shop_id", SHOP_NO));
        assertThatThrownBy(() -> service.send(STRANGER, vo.getId(), Map.of("text", "你好")))
                .isInstanceOf(BizException.class)
                .extracting(e -> ((BizException) e).getErrorCode())
                .isEqualTo(ErrorCode.NOT_FOUND);
        assertThat(mapper.messages).isEmpty();
    }

    @Test
    @DisplayName("发消息：空内容/超长/未知字段 → 400")
    void contentValidation() {
        ConversationVO vo = service.createConversation(BUYER, Map.of("shop_id", SHOP_NO));

        assertThatThrownBy(() -> service.send(BUYER, vo.getId(), Map.of("text", " ")))
                .isInstanceOf(BizException.class)
                .extracting(e -> ((BizException) e).getErrorCode())
                .isEqualTo(ErrorCode.INVALID_PARAM);

        String tooLong = "瓷".repeat(MessageService.CONTENT_MAX + 1);
        assertThatThrownBy(() -> service.send(BUYER, vo.getId(), Map.of("text", tooLong)))
                .isInstanceOf(BizException.class)
                .extracting(e -> ((BizException) e).getErrorCode())
                .isEqualTo(ErrorCode.INVALID_PARAM);

        assertThatThrownBy(() -> service.send(BUYER, vo.getId(), Map.of("text", "hi", "user_id", 1)))
                .isInstanceOf(BizException.class)
                .extracting(e -> ((BizException) e).getErrorCode())
                .isEqualTo(ErrorCode.INVALID_PARAM);
    }

    @Test
    @DisplayName("发消息：图片消息必须带 media_key")
    void imageRequiresMediaKey() {
        ConversationVO vo = service.createConversation(BUYER, Map.of("shop_id", SHOP_NO));
        assertThatThrownBy(() -> service.send(BUYER, vo.getId(),
                Map.of("message_type", "image")))
                .isInstanceOf(BizException.class)
                .extracting(e -> ((BizException) e).getErrorCode())
                .isEqualTo(ErrorCode.INVALID_PARAM);

        MessageVO sent = service.send(BUYER, vo.getId(),
                Map.of("message_type", "image", "media_key", "chat/1/a.jpg"));
        assertThat(sent.getMessageType()).isEqualTo("image");
        assertThat(sent.getMediaKey()).isEqualTo("chat/1/a.jpg");
    }

    @Test
    @DisplayName("频控：同会话 1 秒内连发第二条 → 429/42901")
    void rateLimitInterval() {
        ConversationVO vo = service.createConversation(BUYER, Map.of("shop_id", SHOP_NO));
        service.send(BUYER, vo.getId(), Map.of("text", "第一条"));

        assertThatThrownBy(() -> service.send(BUYER, vo.getId(), Map.of("text", "第二条")))
                .isInstanceOf(BizException.class)
                .extracting(e -> ((BizException) e).getErrorCode())
                .isEqualTo(ErrorCode.RATE_LIMITED);
    }

    @Test
    @DisplayName("频控：60 秒内达到 20 条后拒绝")
    void rateLimitPerMinute() {
        ConversationVO vo = service.createConversation(BUYER, Map.of("shop_id", SHOP_NO));
        mapper.recentOwnMessages = MessageService.MAX_PER_MINUTE;
        mapper.lastOwnMessageAt = LocalDateTime.now().minusSeconds(5);

        assertThatThrownBy(() -> service.send(BUYER, vo.getId(), Map.of("text", "再发一条")))
                .isInstanceOf(BizException.class)
                .extracting(e -> ((BizException) e).getErrorCode())
                .isEqualTo(ErrorCode.RATE_LIMITED);
    }

    @Test
    @DisplayName("已读：非成员 404，成员写入位点")
    void markRead() {
        ConversationVO vo = service.createConversation(BUYER, Map.of("shop_id", SHOP_NO));

        assertThatThrownBy(() -> service.markRead(STRANGER, vo.getId()))
                .isInstanceOf(BizException.class)
                .extracting(e -> ((BizException) e).getErrorCode())
                .isEqualTo(ErrorCode.NOT_FOUND);

        service.markRead(BUYER, vo.getId());
        assertThat(mapper.lastReadUserId).isEqualTo(BUYER);
    }

    @Test
    @DisplayName("店铺留言：按 sid 建/复用会话并落首条消息")
    void leaveShopMessage() {
        MessageVO first = service.leaveShopMessage(BUYER, SHOP_NO, Map.of("text", "请问能定制吗"));
        assertThat(first.getContent()).isEqualTo("请问能定制吗");
        assertThat(mapper.conversations).hasSize(1);

        mapper.lastOwnMessageAt = LocalDateTime.now().minusSeconds(5);
        mapper.recentOwnMessages = 0;
        MessageVO second = service.leaveShopMessage(BUYER, SHOP_NO, Map.of("text", "在线吗"));
        assertThat(second.getContent()).isEqualTo("在线吗");
        assertThat(mapper.conversations).hasSize(1);
    }

    @Test
    @DisplayName("店铺留言：空内容 400")
    void leaveShopMessageRequiresText() {
        assertThatThrownBy(() -> service.leaveShopMessage(BUYER, SHOP_NO, new HashMap<>()))
                .isInstanceOf(BizException.class)
                .extracting(e -> ((BizException) e).getErrorCode())
                .isEqualTo(ErrorCode.INVALID_PARAM);
    }

    /* ============================================================ 内存 mapper */

    static class FakeMessageMapper implements MessageMapper {

        final List<ConversationRow> conversations = new ArrayList<>();
        final List<MemberRow> members = new ArrayList<>();
        final List<MessageRow> messages = new ArrayList<>();

        String shopStatus = "active";
        Long ownedOrderId = null;
        int recentOwnMessages = 0;
        LocalDateTime lastOwnMessageAt = null;
        Long lastReadUserId = null;
        private long seq = 1;

        @Override
        public Long selectConsultConversationId(long buyerUserId, long shopId) {
            for (ConversationRow c : conversations) {
                if ("consult".equals(c.getConversationType())
                        && c.getShopId() != null && c.getShopId() == shopId
                        && isMember(c.getId(), buyerUserId)) {
                    return c.getId();
                }
            }
            return null;
        }

        @Override
        public Long selectPlatformConversationId(long buyerUserId, String title) {
            for (ConversationRow c : conversations) {
                if ("consult".equals(c.getConversationType())
                        && c.getShopId() == null && title.equals(c.getTitle())
                        && isMember(c.getId(), buyerUserId)) {
                    return c.getId();
                }
            }
            return null;
        }

        @Override
        public ConversationRow selectConversation(long id) {
            return conversations.stream().filter(c -> c.getId() == id).findFirst().orElse(null);
        }

        @Override
        public MemberRow selectMember(long conversationId, long userId) {
            return members.stream()
                    .filter(m -> m.getConversationId() == conversationId && m.getUserId() == userId)
                    .findFirst().orElse(null);
        }

        @Override
        public int insertConversation(ConversationRow row) {
            row.setId(seq++);
            row.setCreatedAt(LocalDateTime.now());
            row.setUpdatedAt(row.getCreatedAt());
            conversations.add(row);
            return 1;
        }

        @Override
        public int insertMemberIgnore(long conversationId, long userId, String memberRole) {
            if (selectMember(conversationId, userId) != null) {
                return 0;
            }
            MemberRow row = new MemberRow();
            row.setId(seq++);
            row.setConversationId(conversationId);
            row.setUserId(userId);
            row.setMemberRole(memberRole);
            members.add(row);
            return 1;
        }

        @Override
        public int touchConversation(long id) {
            return 1;
        }

        @Override
        public int insertMessage(long conversationId, long senderUserId, String messageType,
                                 String content, String mediaKey) {
            MessageRow row = new MessageRow();
            row.setId(seq++);
            row.setConversationId(conversationId);
            row.setSenderUserId(senderUserId);
            row.setMessageType(messageType);
            row.setContent(content);
            row.setMediaKey(mediaKey);
            row.setCreatedAt(LocalDateTime.now());
            messages.add(row);
            // 真实 SQL 会写入 created_at，频控按它判定"两条之间至少 1 秒"，这里同步维护
            lastOwnMessageAt = row.getCreatedAt();
            return 1;
        }

        @Override
        public MessageRow selectMessage(long id) {
            return messages.stream().filter(m -> m.getId() == id).findFirst().orElse(null);
        }

        @Override
        public Long selectLatestOwnMessageId(long conversationId, long userId) {
            Long latest = null;
            for (MessageRow m : messages) {
                if (m.getConversationId() == conversationId && m.getSenderUserId() == userId) {
                    latest = m.getId();
                }
            }
            return latest;
        }

        @Override
        public int updateLastRead(long conversationId, long userId) {
            lastReadUserId = userId;
            MemberRow m = selectMember(conversationId, userId);
            if (m != null) {
                m.setLastReadAt(LocalDateTime.now());
            }
            return 1;
        }

        @Override
        public LocalDateTime selectLastOwnMessageAt(long conversationId, long userId) {
            return lastOwnMessageAt;
        }

        @Override
        public int countRecentOwnMessages(long conversationId, long userId, int seconds) {
            return recentOwnMessages;
        }

        @Override
        public ShopRef selectShopById(long id) {
            return id == SHOP_ID ? shop() : null;
        }

        @Override
        public ShopRef selectShopByNo(String shopNo) {
            return SHOP_NO.equals(shopNo) ? shop() : null;
        }

        @Override
        public Long selectBuyerOrderId(long orderId, long buyerUserId) {
            return ownedOrderId != null && ownedOrderId == orderId ? orderId : null;
        }

        private ShopRef shop() {
            ShopRef ref = new ShopRef();
            ref.setId(SHOP_ID);
            ref.setShopNo(SHOP_NO);
            ref.setName("青瓷小铺");
            ref.setStatus(shopStatus);
            return ref;
        }

        private boolean isMember(long conversationId, long userId) {
            return selectMember(conversationId, userId) != null;
        }

        /* ---------- 读接口（本测试聚焦写路径，读返回空集合即可） ---------- */

        @Override
        public java.util.List<ConversationSummaryRow> selectSummaries(long userId, int limit) {
            return java.util.List.of();
        }

        @Override
        public ConversationSummaryRow selectSummary(long conversationId, long userId) {
            return null;
        }

        @Override
        public java.util.List<MessageRow> selectRecentMessages(long conversationId, int limit) {
            return java.util.List.of();
        }

        @Override
        public java.util.List<ShopBoardRow> selectShopBoardMessages(long shopId, int limit) {
            return java.util.List.of();
        }

        @Override
        public int countUnread(long conversationId, long userId) {
            return 0;
        }
    }
}
