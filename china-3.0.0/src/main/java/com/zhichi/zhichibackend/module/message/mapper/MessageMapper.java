package com.zhichi.zhichibackend.module.message.mapper;

import lombok.Data;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 会话 / 成员 / 消息（W6-2）。
 *
 * <p>三张表的分工：{@code conversation} 是会话主体（可绑店铺或订单）、
 * {@code conversation_member} 是参与者与已读位点、{@code message} 是消息。
 *
 * <p><b>没有"会话唯一键"</b>：同一买家对同一店铺可以有多条会话（换话题、旧会话已归档等），
 * 因此"复用已有会话"由服务层按 (type, shop_id, 买家成员) 查最近一条实现，
 * 并发下可能建出两条会话——不构成资金/权限问题（消息不会串），因此<b>不新增唯一索引</b>。
 *
 * <p><b>归属</b>：发消息 / 已读前必须先用 {@link #selectMember} 确认成员身份，
 * 非成员一律 404（与 {@code ShopGuard} 同一口径：不泄露会话是否存在）。
 */
@Mapper
public interface MessageMapper {

    /** 按店铺 + 买家找最近的咨询会话（用于"同店同买家复用"）；无则 null。 */
    Long selectConsultConversationId(@Param("buyerUserId") long buyerUserId, @Param("shopId") long shopId);

    /** 平台客服会话（无店铺）按标题 + 买家复用。 */
    Long selectPlatformConversationId(@Param("buyerUserId") long buyerUserId, @Param("title") String title);

    ConversationRow selectConversation(@Param("id") long id);

    MemberRow selectMember(@Param("conversationId") long conversationId, @Param("userId") long userId);

    int insertConversation(ConversationRow row);

    int insertMemberIgnore(@Param("conversationId") long conversationId,
                           @Param("userId") long userId,
                           @Param("memberRole") String memberRole);

    int touchConversation(@Param("id") long id);

    int insertMessage(@Param("conversationId") long conversationId,
                      @Param("senderUserId") long senderUserId,
                      @Param("messageType") String messageType,
                      @Param("content") String content,
                      @Param("mediaKey") String mediaKey);

    MessageRow selectMessage(@Param("id") long id);

    /** 该会话内本人最新的消息 id（插入后回读用，见 {@code MessageService#lastInsertedId}）。 */
    Long selectLatestOwnMessageId(@Param("conversationId") long conversationId,
                                  @Param("userId") long userId);

    int updateLastRead(@Param("conversationId") long conversationId, @Param("userId") long userId);

    /** 距今天最近一条本人消息的时间（频控用）；无消息返回 null。 */
    LocalDateTime selectLastOwnMessageAt(@Param("conversationId") long conversationId,
                                         @Param("userId") long userId);

    /** 最近 {@code seconds} 秒内本人在该会话发出的消息条数（频控用）。 */
    int countRecentOwnMessages(@Param("conversationId") long conversationId,
                               @Param("userId") long userId,
                               @Param("seconds") int seconds);

    /** 店铺解析：同时支持数字主键与 shop_no（前端传的是 sid）。 */
    ShopRef selectShopById(@Param("id") long id);

    ShopRef selectShopByNo(@Param("shopNo") String shopNo);

    /**
     * 订单归属校验（{@code order_id} 建会话时用）：只回主键，非本人返回 null。
     *
     * <p>会话绑定订单必须是买家本人的订单——否则任何人可以用别人的订单号
     * 把会话挂到他人的订单上（消息不会串，但会话列表会错乱，且泄露"该订单存在"）。
     */
    Long selectBuyerOrderId(@Param("orderId") long orderId, @Param("buyerUserId") long buyerUserId);

    /* ============================ 读（列表 / 详情 / 留言板） ============================ */

    /**
     * 我的会话列表：只返回我作为成员的会话，按最后活跃时间倒序。
     *
     * <p>未读数与最后一条预览都在 SQL 里算：前者依赖 {@code last_read_at}，
     * 后者需要"最后一条未撤回消息"。放到服务层逐条查会变成 N+1。
     */
    List<ConversationSummaryRow> selectSummaries(@Param("userId") long userId, @Param("limit") int limit);

    /** 单个会话的摘要（详情接口用）；非本成员返回 null。 */
    ConversationSummaryRow selectSummary(@Param("conversationId") long conversationId,
                                         @Param("userId") long userId);

    /**
     * 会话内最近 {@code limit} 条消息，按时间正序返回（最早的在前）。
     *
     * <p>先倒序取 N 条再翻转，避免"取最早 N 条"导致用户看不到最新对话。
     */
    List<MessageRow> selectRecentMessages(@Param("conversationId") long conversationId,
                                          @Param("limit") int limit);

    /**
     * 店铺留言板：该店铺所有咨询会话里的消息，最近 {@code limit} 条（时间正序）。
     *
     * <p>带发送者昵称与角色：留言板是公开区，只给正文等于让所有人变成匿名。
     */
    List<ShopBoardRow> selectShopBoardMessages(@Param("shopId") long shopId, @Param("limit") int limit);

    /** 会话未读数（详情接口复用列表口径，避免两处算法漂移）。 */
    int countUnread(@Param("conversationId") long conversationId, @Param("userId") long userId);

    @Data
    class ConversationSummaryRow {
        private Long id;
        private String conversationType;
        private String title;
        private Long shopId;
        private String shopName;
        private Long orderId;
        private String orderNo;
        private String memberRole;
        private Integer unreadCount;
        private String lastText;
        private LocalDateTime updatedAt;
    }

    @Data
    class ShopBoardRow {
        private Long id;
        private Long conversationId;
        private Long senderUserId;
        private String senderUserNo;
        private String senderNickname;
        private String senderRole;
        private String messageType;
        private String content;
        private String mediaKey;
        private LocalDateTime createdAt;
    }

    @Data
    class ConversationRow {
        private Long id;
        private String conversationType;
        private Long shopId;
        private Long orderId;
        private String title;
        private LocalDateTime createdAt;
        private LocalDateTime updatedAt;
    }

    @Data
    class MemberRow {
        private Long id;
        private Long conversationId;
        private Long userId;
        private String memberRole;
        private LocalDateTime lastReadAt;
    }

    @Data
    class MessageRow {
        private Long id;
        private Long conversationId;
        private Long senderUserId;
        private String messageType;
        private String content;
        private String mediaKey;
        private LocalDateTime createdAt;
        private LocalDateTime recalledAt;
    }

    @Data
    class ShopRef {
        private Long id;
        private String shopNo;
        private String name;
        private String status;
        private LocalDateTime deletedAt;
    }
}
