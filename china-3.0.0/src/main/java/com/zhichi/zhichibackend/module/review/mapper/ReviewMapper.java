package com.zhichi.zhichibackend.module.review.mapper;

import lombok.Data;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 作品评价（读模型 + W6-5 写模型）。
 *
 * <p><b>唯一性由数据库仲裁</b>：{@code product_review.uk_order_item}（{@code order_item_id}）是
 * "一单一行只能评一次"的唯一事实来源，服务层只做预查（给出可读文案），
 * 并发下仍以插入撞唯一键为准（{@code DuplicateKeyException} → 409）。
 *
 * <p><b>评价统计不落库</b>：{@code product} 无评分/评价数列，好评率与平均分由前端按
 * {@code GET /products/{id}/reviews} 的原始列表聚合，避免两边口径漂移（沿用 T0 前的既有约定）。
 */
@Mapper
public interface ReviewMapper {

    /**
     * 作品评价列表。
     *
     * <p>SQL 内联 product + shop 判定（on_sale、店铺未删、测试隔离），
     * 不会出现"只过滤评价表、漏掉商品与店铺"的情况。
     *
     * @param includeTest 是否允许测试店铺作品的评价（dev 直访开关）
     */
    List<ReviewRow> selectByProduct(@Param("productId") Long productId,
                                    @Param("limit") int limit,
                                    @Param("includeTest") boolean includeTest);

    /**
     * 作品是否对当前访问者可见（存在 + on_sale + 店铺未删 + 测试隔离）。
     * 用于把"不可见"表达成 404，而不是返回 200 空列表。
     */
    int countVisibleProduct(@Param("productId") Long productId,
                            @Param("includeTest") boolean includeTest);

    List<MediaRow> selectMedia(@Param("reviewIds") List<Long> reviewIds);

    List<TagRow> selectTags(@Param("reviewIds") List<Long> reviewIds);

    List<FollowupRow> selectFollowups(@Param("reviewIds") List<Long> reviewIds);

    /* ============================================================
     * W6-5 写模型
     * ============================================================ */

    /**
     * 待评价订单行：买家本人、订单已完成、且该行尚未评价。
     *
     * <p>用 LEFT JOIN 判"未评价"而不是回查应用侧集合：一次 SQL 出结果，
     * 不存在"分页后才发现已评价"的漏判。
     */
    List<PendingRow> selectPendingItems(@Param("buyerId") long buyerId,
                                        @Param("limit") int limit);

    /**
     * 定位"订单 + 作品"对应的订单商品行，并带回订单归属与状态。
     *
     * <p>归属（{@code buyer_user_id}）、状态（{@code orders.status}）、
     * 已评次数（{@code reviewed}）一次取回，服务层不再分三次查——少一次往返就少一处漏判。
     *
     * @return 无匹配返回 {@code null}（调用方按 404 处理，不区分"单不存在"与"行不存在"）
     */
    OrderItemRow selectOrderItemForReview(@Param("orderNo") String orderNo,
                                         @Param("productId") long productId);

    /** 该订单行是否已有评价（预查，给可读文案；并发仲裁仍靠唯一键）。 */
    int countReviewByOrderItem(@Param("orderItemId") long orderItemId);

    /** 该订单下已评价的行数（{@code POST /reviews/mine/orders} 的判定依据）。 */
    int countReviewsByOrder(@Param("orderNo") String orderNo, @Param("buyerId") long buyerId);

    int insertReview(InsertRow row);

    /** 评价图片（{@code review_media}），{@code objectKey} 必须是本人上传且 {@code scope=review}。 */
    int insertMedia(MediaRow row);

    /** 评价标签（{@code review_tag}），{@code uk_review_tag} 保证同评价内不重复。 */
    int insertTag(TagRow row);

    /** 追评（{@code review_followup}）。 */
    int insertFollowup(@Param("reviewId") long reviewId,
                       @Param("userId") long userId,
                       @Param("content") String content);

    /** 按主键回读（写入后返回体用，保证返回的是库里真实落下的值）。 */
    ReviewRow selectById(@Param("id") long id);

    @Data
    class OrderItemRow {
        private Long orderItemId;
        private Long orderId;
        private String orderNo;
        /** {@code orders.status}：只有 completed 可评。 */
        private String status;
        private Long buyerUserId;
        private Long productId;
        private Long shopId;
        private Long shopOrderId;
        private BigDecimal lineAmount;
        private String title;
        /** 该订单行已有评价条数（0 = 可评）。 */
        private Integer reviewed;
        /** 作品是否仍可评（存在、未软删）。 */
        private Long productExists;
    }

    @Data
    class PendingRow {
        private String orderNo;
        private String shopOrderNo;
        private Long orderItemId;
        private Long productId;
        private String title;
        private String cover;
        private String shopName;
        private LocalDateTime completedAt;
    }

    @Data
    class InsertRow {
        private Long id;
        private Long orderItemId;
        private Long productId;
        private Long shopId;
        private Long userId;
        private Integer stars;
        private String content;
        private Boolean isAnonymous;
    }

    @Data
    class ReviewRow {
        private Long id;
        private Integer stars;
        private String content;
        private Boolean isAnonymous;
        private LocalDateTime createdAt;
        private String nickname;
    }

    @Data
    class MediaRow {
        private Long reviewId;
        private String objectKey;
        private Integer sortNo;
    }

    @Data
    class TagRow {
        private Long reviewId;
        private String tagName;
        private Integer sortNo;
    }

    @Data
    class FollowupRow {
        private Long reviewId;
        private String content;
        private LocalDateTime createdAt;
    }
}
