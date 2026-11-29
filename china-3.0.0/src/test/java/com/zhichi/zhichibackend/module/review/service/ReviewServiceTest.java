package com.zhichi.zhichibackend.module.review.service;

import com.zhichi.zhichibackend.support.TestMediaResolver;

import com.zhichi.zhichibackend.common.exception.BizException;
import com.zhichi.zhichibackend.config.ContentProperties;
import com.zhichi.zhichibackend.module.media.mapper.MediaObjectMapper;
import com.zhichi.zhichibackend.module.review.mapper.ReviewMapper;
import com.zhichi.zhichibackend.module.review.vo.PendingReviewVO;
import com.zhichi.zhichibackend.module.review.vo.ReviewVO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DuplicateKeyException;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 评价写接口单测（W6-5）。
 *
 * <p>用内存 mapper（不连库、不起 Spring）：评价的规则几乎全是"判定 + 抛码"，
 * 数据库只承担唯一键仲裁，用假实现即可覆盖全部判定分支。
 *
 * <p>唯一键语义刻意复现：{@code insertReview} 命中同 {@code order_item_id} 抛
 * {@code DuplicateKeyException}，用于验证并发下的 409 路径。
 */
class ReviewServiceTest {

    private static final long BUYER = 117L;
    private static final long OTHER = 120L;
    private static final long PRODUCT = 1001L;
    private static final long SHOP = 22L;
    private static final String ORDER_NO = "ZC260101000001";

    private FakeReviewMapper reviews;
    private FakeMediaMapper media;
    private ReviewService service;

    @BeforeEach
    void setUp() {
        reviews = new FakeReviewMapper();
        media = new FakeMediaMapper();
        ContentProperties props = new ContentProperties();
        props.setAllowTestDirectAccess(false);
        service = new ReviewService(reviews, media, props, TestMediaResolver.create());

        reviews.item = item(ORDER_NO, "completed", BUYER, PRODUCT, 0);
        media.add("reviews/117/a.jpg", BUYER, "review");
        media.add("shops/22/cover.jpg", BUYER, "shop");
    }

    /* ---------------- 正常路径 ---------------- */

    @Test
    @DisplayName("① 正常提交：写入评价 + 图片 + 标签 + 追评，返回体与写入值一致")
    void createWritesReviewAndAttachments() {
        Map<String, Object> body = body(5, "釉色很稳，包装扎实");
        body.put("imgs", List.of("reviews/117/a.jpg"));
        body.put("tags", List.of("手感好", "包装好"));
        body.put("append", "用了一周再补充：不挂茶渍");
        body.put("anon", false);

        ReviewVO vo = service.create(BUYER, body);

        assertThat(vo.getId()).isEqualTo(1L);
        assertThat(vo.getStars()).isEqualTo(5);
        assertThat(vo.getText()).isEqualTo("釉色很稳，包装扎实");
        assertThat(vo.getImgs()).containsExactly("reviews/117/a.jpg");
        assertThat(vo.getTags()).containsExactly("手感好", "包装好");
        assertThat(vo.getAppend()).isEqualTo("用了一周再补充：不挂茶渍");
        assertThat(vo.getAnon()).isFalse();

        assertThat(reviews.inserted).hasSize(1);
        ReviewMapper.InsertRow row = reviews.inserted.get(0);
        assertThat(row.getOrderItemId()).isEqualTo(11L);
        assertThat(row.getProductId()).isEqualTo(PRODUCT);
        assertThat(row.getShopId()).isEqualTo(SHOP);
        assertThat(row.getUserId()).isEqualTo(BUYER);
        assertThat(reviews.media).hasSize(1);
        assertThat(reviews.tags).containsExactly("手感好", "包装好");
        assertThat(reviews.followups).hasSize(1);
    }

    @Test
    @DisplayName("② 匿名默认 true；不传 imgs/tags/append 也能提交")
    void createDefaults() {
        ReviewVO vo = service.create(BUYER, body(4, "还行"));

        assertThat(vo.getAnon()).isTrue();
        assertThat(vo.getImgs()).isEmpty();
        assertThat(vo.getTags()).isEmpty();
        assertThat(vo.getAppend()).isEmpty();
    }

    /* ---------------- 归属与状态 ---------------- */

    @Test
    @DisplayName("③ 他人订单 → 404（不确认存在性）")
    void createRejectsOtherBuyer() {
        assertThatThrownBy(() -> service.create(OTHER, body(5, "不是我的单")))
                .isInstanceOf(BizException.class)
                .extracting(e -> ((BizException) e).getErrorCode().code())
                .isEqualTo(40401);
    }

    @Test
    @DisplayName("④ 未完成订单 → 409（只有 completed 可评）")
    void createRejectsNonCompletedOrder() {
        reviews.item = item(ORDER_NO, "shipped", BUYER, PRODUCT, 0);

        assertThatThrownBy(() -> service.create(BUYER, body(5, "还没收货")))
                .isInstanceOf(BizException.class)
                .extracting(e -> ((BizException) e).getErrorCode().code())
                .isEqualTo(40901);
    }

    @Test
    @DisplayName("⑤ 重复评价 → 409；并发撞唯一键同样 409（不产生第二条）")
    void createRejectsDuplicate() {
        reviews.item = item(ORDER_NO, "completed", BUYER, PRODUCT, 1);
        assertThatThrownBy(() -> service.create(BUYER, body(5, "重复")))
                .isInstanceOf(BizException.class)
                .extracting(e -> ((BizException) e).getErrorCode().code())
                .isEqualTo(40901);

        // 预查为 0 但插入撞唯一键（并发场景）
        reviews.item = item(ORDER_NO, "completed", BUYER, PRODUCT, 0);
        reviews.throwDuplicate = true;
        assertThatThrownBy(() -> service.create(BUYER, body(5, "并发重复")))
                .isInstanceOf(BizException.class)
                .extracting(e -> ((BizException) e).getErrorCode().code())
                .isEqualTo(40901);
        assertThat(reviews.inserted).isEmpty();
    }

    @Test
    @DisplayName("⑥ 订单/作品不匹配 → 404")
    void createRejectsUnknownOrderItem() {
        reviews.item = null;
        assertThatThrownBy(() -> service.create(BUYER, body(5, "找不到单")))
                .isInstanceOf(BizException.class)
                .extracting(e -> ((BizException) e).getErrorCode().code())
                .isEqualTo(40401);
    }

    @Test
    @DisplayName("⑦ 作品已删 → 409")
    void createRejectsDeletedProduct() {
        reviews.item = item(ORDER_NO, "completed", BUYER, PRODUCT, 0);
        reviews.item.setProductExists(0L);

        assertThatThrownBy(() -> service.create(BUYER, body(5, "作品没了")))
                .isInstanceOf(BizException.class)
                .extracting(e -> ((BizException) e).getErrorCode().code())
                .isEqualTo(40901);
    }

    /* ---------------- 内容校验 ---------------- */

    @Test
    @DisplayName("⑧ 星级越界 / 正文空 / 正文超长 → 400")
    void createValidatesStarsAndText() {
        assertThatThrownBy(() -> service.create(BUYER, body(0, "x"))).isInstanceOf(BizException.class);
        assertThatThrownBy(() -> service.create(BUYER, body(6, "x"))).isInstanceOf(BizException.class);

        Map<String, Object> blank = body(5, "   ");
        assertThatThrownBy(() -> service.create(BUYER, blank)).isInstanceOf(BizException.class);

        Map<String, Object> longText = body(5, "字".repeat(1025));
        assertThatThrownBy(() -> service.create(BUYER, longText)).isInstanceOf(BizException.class);
    }

    @Test
    @DisplayName("⑨ 未知字段 → 400（user 等展示字段不接受）")
    void createRejectsUnknownField() {
        Map<String, Object> body = body(5, "正常");
        body.put("user", "我");

        assertThatThrownBy(() -> service.create(BUYER, body))
                .isInstanceOf(BizException.class)
                .extracting(e -> ((BizException) e).getErrorCode().code())
                .isEqualTo(40001);
    }

    @Test
    @DisplayName("⑩ 图片：他人素材 / scope 非 review / 不存在 / 超过 9 张 → 400")
    void createValidatesMedia() {
        media.add("reviews/120/b.jpg", OTHER, "review");

        assertThatThrownBy(() -> service.create(BUYER, withImgs(List.of("reviews/120/b.jpg"))))
                .isInstanceOf(BizException.class)
                .extracting(e -> ((BizException) e).getErrorCode().code())
                .isEqualTo(40001);

        assertThatThrownBy(() -> service.create(BUYER, withImgs(List.of("shops/22/cover.jpg"))))
                .isInstanceOf(BizException.class)
                .extracting(e -> ((BizException) e).getErrorCode().code())
                .isEqualTo(40001);

        assertThatThrownBy(() -> service.create(BUYER, withImgs(List.of("reviews/117/none.jpg"))))
                .isInstanceOf(BizException.class)
                .extracting(e -> ((BizException) e).getErrorCode().code())
                .isEqualTo(40001);

        List<String> ten = new ArrayList<>();
        for (int i = 0; i < 10; i++) {
            ten.add("reviews/117/" + i + ".jpg");
        }
        assertThatThrownBy(() -> service.create(BUYER, withImgs(ten))).isInstanceOf(BizException.class);
    }

    @Test
    @DisplayName("⑪ 标签：超过 6 个 / 重复 / 超长 → 400")
    void createValidatesTags() {
        Map<String, Object> seven = body(5, "标签太多");
        seven.put("tags", List.of("a", "b", "c", "d", "e", "f", "g"));
        assertThatThrownBy(() -> service.create(BUYER, seven)).isInstanceOf(BizException.class);

        Map<String, Object> dup = body(5, "标签重复");
        dup.put("tags", List.of("好看", "好看"));
        assertThatThrownBy(() -> service.create(BUYER, dup)).isInstanceOf(BizException.class);

        Map<String, Object> tooLong = body(5, "标签超长");
        tooLong.put("tags", List.of("标".repeat(33)));
        assertThatThrownBy(() -> service.create(BUYER, tooLong)).isInstanceOf(BizException.class);
    }

    /* ---------------- 待评价列表 / 标记 ---------------- */

    @Test
    @DisplayName("⑫ 待评价列表：只返回本人已完成且未评价的行")
    void pendingOrdersFilters() {
        reviews.pending.add(pending(ORDER_NO, 11L, PRODUCT));
        List<PendingReviewVO> list = service.pendingOrders(BUYER, 50);

        assertThat(list).hasSize(1);
        assertThat(list.get(0).getOrderNo()).isEqualTo(ORDER_NO);
        assertThat(list.get(0).getOrderItemId()).isEqualTo("11");
        assertThat(list.get(0).getProductId()).isEqualTo(String.valueOf(PRODUCT));
        assertThat(reviews.pendingLimit).isEqualTo(50);
    }

    @Test
    @DisplayName("⑬ 标记已评价：有评价 → 200；无评价 → 409")
    void markReviewedIsIdempotentCheck() {
        reviews.countByOrder = 1;
        Map<String, Object> ok = service.markReviewed(BUYER, Map.of("order_no", ORDER_NO));
        assertThat(ok.get("reviewed")).isEqualTo(true);
        assertThat(ok.get("count")).isEqualTo(1);

        reviews.countByOrder = 0;
        assertThatThrownBy(() -> service.markReviewed(BUYER, Map.of("order_no", ORDER_NO)))
                .isInstanceOf(BizException.class)
                .extracting(e -> ((BizException) e).getErrorCode().code())
                .isEqualTo(40901);
    }

    @Test
    @DisplayName("⑭ 标记已评价：缺 order_no / 多余字段 → 400")
    void markReviewedValidatesBody() {
        assertThatThrownBy(() -> service.markReviewed(BUYER, Map.of()))
                .isInstanceOf(BizException.class);
        assertThatThrownBy(() -> service.markReviewed(BUYER, Map.of("order_no", ORDER_NO, "reviewed", true)))
                .isInstanceOf(BizException.class)
                .extracting(e -> ((BizException) e).getErrorCode().code())
                .isEqualTo(40001);
    }

    /* ---------------- 夹具 ---------------- */

    private static Map<String, Object> body(int stars, String text) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("order_no", ORDER_NO);
        body.put("product_id", PRODUCT);
        body.put("stars", stars);
        body.put("text", text);
        return body;
    }

    private static Map<String, Object> withImgs(List<String> imgs) {
        Map<String, Object> body = body(5, "带图评价");
        body.put("imgs", imgs);
        return body;
    }

    private static ReviewMapper.OrderItemRow item(String orderNo, String status, long buyer,
                                                 long productId, int reviewed) {
        ReviewMapper.OrderItemRow row = new ReviewMapper.OrderItemRow();
        row.setOrderItemId(11L);
        row.setOrderId(1L);
        row.setOrderNo(orderNo);
        row.setStatus(status);
        row.setBuyerUserId(buyer);
        row.setProductId(productId);
        row.setShopId(SHOP);
        row.setShopOrderId(2L);
        row.setTitle("青花盖碗");
        row.setReviewed(reviewed);
        row.setProductExists(1L);
        return row;
    }

    private static ReviewMapper.PendingRow pending(String orderNo, long itemId, long productId) {
        ReviewMapper.PendingRow row = new ReviewMapper.PendingRow();
        row.setOrderNo(orderNo);
        row.setShopOrderNo(orderNo + "-1");
        row.setOrderItemId(itemId);
        row.setProductId(productId);
        row.setTitle("青花盖碗");
        row.setCover("products/1001/cover.jpg");
        row.setShopName("青瓷小铺");
        row.setCompletedAt(LocalDateTime.now());
        return row;
    }

    /* ---------------- 内存 mapper ---------------- */

    static class FakeReviewMapper implements ReviewMapper {

        ReviewMapper.OrderItemRow item;
        boolean throwDuplicate = false;
        int countByOrder = 0;
        int pendingLimit = -1;
        final List<InsertRow> inserted = new ArrayList<>();
        final List<MediaRow> media = new ArrayList<>();
        final List<String> tags = new ArrayList<>();
        final List<String> followups = new ArrayList<>();
        final List<PendingRow> pending = new ArrayList<>();
        final Set<Long> reviewedItems = new LinkedHashSet<>();
        private long seq = 1;

        @Override
        public List<ReviewRow> selectByProduct(Long productId, int limit, boolean includeTest) {
            return List.of();
        }

        @Override
        public int countVisibleProduct(Long productId, boolean includeTest) {
            return 1;
        }

        @Override
        public List<MediaRow> selectMedia(List<Long> reviewIds) {
            return List.of();
        }

        @Override
        public List<TagRow> selectTags(List<Long> reviewIds) {
            return List.of();
        }

        @Override
        public List<FollowupRow> selectFollowups(List<Long> reviewIds) {
            return List.of();
        }

        @Override
        public List<PendingRow> selectPendingItems(long buyerId, int limit) {
            pendingLimit = limit;
            return pending;
        }

        @Override
        public OrderItemRow selectOrderItemForReview(String orderNo, long productId) {
            return item;
        }

        @Override
        public int countReviewByOrderItem(long orderItemId) {
            return reviewedItems.contains(orderItemId) ? 1 : 0;
        }

        @Override
        public int countReviewsByOrder(String orderNo, long buyerId) {
            return countByOrder;
        }

        @Override
        public int insertReview(InsertRow row) {
            if (throwDuplicate || !reviewedItems.add(row.getOrderItemId())) {
                throw new DuplicateKeyException("uk_order_item");
            }
            row.setId(seq++);
            inserted.add(row);
            return 1;
        }

        @Override
        public int insertMedia(MediaRow row) {
            media.add(row);
            return 1;
        }

        @Override
        public int insertTag(TagRow row) {
            tags.add(row.getTagName());
            return 1;
        }

        @Override
        public int insertFollowup(long reviewId, long userId, String content) {
            followups.add(content);
            return 1;
        }

        @Override
        public ReviewRow selectById(long id) {
            ReviewRow row = new ReviewRow();
            row.setId(id);
            InsertRow ins = inserted.isEmpty() ? null : inserted.get(inserted.size() - 1);
            row.setStars(ins == null ? 5 : ins.getStars());
            row.setContent(ins == null ? "" : ins.getContent());
            row.setIsAnonymous(ins != null && Boolean.TRUE.equals(ins.getIsAnonymous()));
            row.setCreatedAt(LocalDateTime.now());
            row.setNickname("测试用户");
            return row;
        }
    }

    static class FakeMediaMapper implements MediaObjectMapper {

        final Map<String, MediaObjectRow> rows = new LinkedHashMap<>();

        void add(String key, long owner, String scope) {
            MediaObjectRow row = new MediaObjectRow();
            row.setObjectKey(key);
            row.setOwnerUserId(owner);
            row.setScope(scope);
            rows.put(key, row);
        }

        @Override
        public int insert(MediaObjectRow row) {
            throw new UnsupportedOperationException();
        }

        @Override
        public MediaObjectRow selectByKey(String objectKey) {
            return rows.get(objectKey);
        }

        @Override
        public List<MediaObjectRow> selectByKeys(Collection<String> keys) {
            List<MediaObjectRow> out = new ArrayList<>();
            for (String key : keys) {
                if (rows.containsKey(key)) {
                    out.add(rows.get(key));
                }
            }
            return out;
        }

        @Override
        public int softDelete(long id, java.time.LocalDateTime at) {
            throw new UnsupportedOperationException();
        }
    }
}
