package com.zhichi.zhichibackend.module.review.service;

import com.zhichi.zhichibackend.common.exception.BizException;
import com.zhichi.zhichibackend.common.exception.ErrorCode;
import com.zhichi.zhichibackend.common.util.Dates;
import com.zhichi.zhichibackend.config.ContentProperties;
import com.zhichi.zhichibackend.module.media.mapper.MediaObjectMapper;
import com.zhichi.zhichibackend.module.media.service.MediaUrlResolver;
import com.zhichi.zhichibackend.module.review.mapper.ReviewMapper;
import com.zhichi.zhichibackend.module.review.vo.PendingReviewVO;
import com.zhichi.zhichibackend.module.review.vo.ReviewVO;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 作品评价（读 + 写）。
 *
 * <p>统计口径（好评率、平均分、星级分布）仍由前端按原始列表计算，
 * 服务端只负责按时间倒序返回原始评价，避免两边口径漂移。
 *
 * <p><b>W6-5 写接口的五条硬规则</b>（对应审计报告 §8 的评价族验收标准）：
 * <ol>
 *   <li><b>只有已完成订单可评</b>：{@code orders.status='completed'}，其余一律 409；</li>
 *   <li><b>只有买家本人可评</b>：订单归属取自库（{@code buyer_user_id}），不看请求体；
 *       他人订单一律 404（不确认存在性）；</li>
 *   <li><b>一个订单行只能评一次</b>：预查 + {@code uk_order_item} 唯一键双重保障，重复 409；</li>
 *   <li><b>内容校验</b>：星级 1–5、正文 1–1024 字、标签 ≤6 个且不重复、图片 ≤9 张；</li>
 *   <li><b>图片必须是本人上传的评价素材</b>：{@code media_object} 中 {@code scope='review'} 且
 *       {@code owner_user_id} = 当前用户，否则 400——不允许把店铺/作品素材挂到评价上。</li>
 * </ol>
 *
 * <p><b>无独立"已评价"标记表</b>：{@code product_review.order_item_id} 本身就是标记，
 * {@code POST /reviews/mine/orders} 只做幂等核对（有评价 → 200，无评价 → 409），
 * 不新增落点、不写第二份真相。
 */
@Service
public class ReviewService {

    private static final Logger log = LoggerFactory.getLogger(ReviewService.class);

    private static final int DEFAULT_LIMIT = 50;
    private static final int MAX_TEXT = 1024;
    private static final int MAX_IMGS = 9;
    private static final int MAX_TAGS = 6;
    private static final int MAX_TAG_LEN = 32;
    private static final int MAX_APPEND = 1024;
    private static final int MAX_OBJECT_KEY = 512;

    /** 请求体白名单：与 {@link ReviewVO} 的字段同名（前端提交与读取用同一套字段名）。 */
    private static final Set<String> ALLOWED_FIELDS = Set.of(
            "order_no", "product_id", "stars", "text", "anon", "imgs", "tags", "append");

    private final ReviewMapper reviewMapper;
    private final MediaObjectMapper mediaMapper;
    private final ContentProperties contentProperties;
    private final MediaUrlResolver urlResolver;

    public ReviewService(ReviewMapper reviewMapper,
                         MediaObjectMapper mediaMapper,
                         ContentProperties contentProperties,
                         MediaUrlResolver urlResolver) {
        this.reviewMapper = reviewMapper;
        this.mediaMapper = mediaMapper;
        this.contentProperties = contentProperties;
        this.urlResolver = urlResolver;
    }

    /* ============================================================
     * 1. 读
     * ============================================================ */

    /**
     * 作品评价。
     *
     * <p>R19：先按"商品 + 所属店铺"判定作品是否对当前访问者可见
     * （存在、on_sale、店铺未删、测试隔离），不可见一律 404——
     * 不能只过滤评价表，也不能用"返回空列表"掩盖作品不可见。
     */
    public List<ReviewVO> byProduct(Long productId, int limit) {
        boolean includeTest = contentProperties.isAllowTestDirectAccess();
        if (reviewMapper.countVisibleProduct(productId, includeTest) == 0) {
            throw BizException.notFound("作品");
        }

        int safeLimit = Math.min(100, Math.max(1, limit <= 0 ? DEFAULT_LIMIT : limit));
        List<ReviewMapper.ReviewRow> rows = reviewMapper.selectByProduct(productId, safeLimit, includeTest);
        if (rows.isEmpty()) {
            return List.of();
        }

        List<Long> ids = rows.stream().map(ReviewMapper.ReviewRow::getId).collect(Collectors.toList());

        Map<Long, List<String>> mediaMap = new HashMap<>();
        for (ReviewMapper.MediaRow m : reviewMapper.selectMedia(ids)) {
            mediaMap.computeIfAbsent(m.getReviewId(), k -> new ArrayList<>())
                    .add(urlResolver.toUrl(m.getObjectKey()));
        }

        Map<Long, List<String>> tagMap = new HashMap<>();
        for (ReviewMapper.TagRow t : reviewMapper.selectTags(ids)) {
            tagMap.computeIfAbsent(t.getReviewId(), k -> new ArrayList<>()).add(t.getTagName());
        }

        Map<Long, List<String>> followupMap = new HashMap<>();
        for (ReviewMapper.FollowupRow f : reviewMapper.selectFollowups(ids)) {
            followupMap.computeIfAbsent(f.getReviewId(), k -> new ArrayList<>()).add(f.getContent());
        }

        List<ReviewVO> result = new ArrayList<>(rows.size());
        for (ReviewMapper.ReviewRow row : rows) {
            boolean anon = Boolean.TRUE.equals(row.getIsAnonymous());
            ReviewVO vo = new ReviewVO();
            vo.setId(row.getId());
            vo.setAnon(anon);
            vo.setUser(anon || row.getNickname() == null ? "" : row.getNickname());
            vo.setStars(row.getStars() == null ? 5 : row.getStars());
            vo.setText(row.getContent() == null ? "" : row.getContent());
            vo.setImgs(mediaMap.getOrDefault(row.getId(), List.of()));
            vo.setTags(tagMap.getOrDefault(row.getId(), List.of()));
            vo.setAppend(String.join(" / ", followupMap.getOrDefault(row.getId(), List.of())));
            vo.setAt(Dates.minute(row.getCreatedAt()));
            result.add(vo);
        }
        return result;
    }

    /** 待评价订单行：买家本人、已完成、未评价。 */
    public List<PendingReviewVO> pendingOrders(long buyerId, int limit) {
        int safeLimit = Math.min(100, Math.max(1, limit <= 0 ? DEFAULT_LIMIT : limit));
        List<PendingReviewVO> result = new ArrayList<>();
        for (ReviewMapper.PendingRow row : reviewMapper.selectPendingItems(buyerId, safeLimit)) {
            PendingReviewVO vo = new PendingReviewVO();
            vo.setOrderNo(row.getOrderNo());
            vo.setShopOrderNo(row.getShopOrderNo());
            vo.setOrderItemId(row.getOrderItemId() == null ? null : String.valueOf(row.getOrderItemId()));
            vo.setProductId(row.getProductId() == null ? null : String.valueOf(row.getProductId()));
            vo.setTitle(row.getTitle() == null ? "" : row.getTitle());
            vo.setCover(urlResolver.toUrl(row.getCover()));
            vo.setShopName(row.getShopName() == null ? "" : row.getShopName());
            vo.setCompletedAt(Dates.minute(row.getCompletedAt()));
            result.add(vo);
        }
        return result;
    }

    /* ============================================================
     * 2. 提交评价
     * ============================================================ */

    @Transactional
    public ReviewVO create(long userId, Map<String, Object> body) {
        if (body == null || body.isEmpty()) {
            throw BizException.invalidParam("请求体不能为空");
        }
        for (String key : body.keySet()) {
            if (!ALLOWED_FIELDS.contains(key)) {
                // 严格白名单：user（展示名）/ stars_text 之类的历史字段一律拒绝，
                // 避免"传了但不生效"的静默歧义
                throw BizException.invalidParam("不支持的字段：" + key);
            }
        }

        String orderNo = requireString(body.get("order_no"), "order_no", 32);
        long productId = requireLong(body.get("product_id"), "product_id");
        int stars = requireStars(body.get("stars"));
        String text = requireText(body.get("text"));
        boolean anon = body.get("anon") == null || asBoolean(body.get("anon"));
        List<String> imgs = requireImgs(userId, body.get("imgs"));
        List<String> tags = requireTags(body.get("tags"));
        String append = optionalText(body.get("append"), MAX_APPEND, "append");

        ReviewMapper.OrderItemRow item = reviewMapper.selectOrderItemForReview(orderNo, productId);
        if (item == null) {
            // 不区分"订单不存在"与"订单里没有这件作品"：两者都会把订单号变成存在性探针
            throw BizException.notFound("订单商品行");
        }
        if (item.getBuyerUserId() == null || item.getBuyerUserId() != userId) {
            throw BizException.notFound("订单商品行");
        }
        if (!"completed".equals(item.getStatus())) {
            throw new BizException(ErrorCode.CONFLICT, "只有已完成订单可以评价");
        }
        if (item.getProductExists() == null || item.getProductExists() == 0) {
            throw new BizException(ErrorCode.CONFLICT, "该作品已下架，无法评价");
        }
        if ((item.getReviewed() != null && item.getReviewed() > 0)
                || reviewMapper.countReviewByOrderItem(item.getOrderItemId()) > 0) {
            throw new BizException(ErrorCode.CONFLICT, "该订单商品已评价，不能重复评价");
        }

        ReviewMapper.InsertRow row = new ReviewMapper.InsertRow();
        row.setOrderItemId(item.getOrderItemId());
        row.setProductId(item.getProductId());
        row.setShopId(item.getShopId());
        row.setUserId(userId);
        row.setStars(stars);
        row.setContent(text);
        row.setIsAnonymous(anon);
        try {
            reviewMapper.insertReview(row);
        } catch (DuplicateKeyException e) {
            // 并发同单：唯一键仲裁失败方按 409 返回，不产生第二条评价
            throw new BizException(ErrorCode.CONFLICT, "该订单商品已评价，不能重复评价");
        }
        if (row.getId() == null) {
            throw new BizException(ErrorCode.INTERNAL_ERROR, "评价保存失败，请稍后重试");
        }

        int seq = 0;
        for (String key : imgs) {
            ReviewMapper.MediaRow media = new ReviewMapper.MediaRow();
            media.setReviewId(row.getId());
            media.setObjectKey(key);
            media.setSortNo(seq++);
            reviewMapper.insertMedia(media);
        }
        seq = 0;
        for (String tag : tags) {
            ReviewMapper.TagRow tagRow = new ReviewMapper.TagRow();
            tagRow.setReviewId(row.getId());
            tagRow.setTagName(tag);
            tagRow.setSortNo(seq++);
            reviewMapper.insertTag(tagRow);
        }
        if (!append.isEmpty()) {
            reviewMapper.insertFollowup(row.getId(), userId, append);
        }

        log.info("提交评价 reviewId={} orderNo={} productId={} buyer={} stars={} imgs={} tags={} anon={}",
                row.getId(), orderNo, productId, userId, stars, imgs.size(), tags.size(), anon);
        return toVO(row.getId(), imgs, tags, append);
    }

    /* ============================================================
     * 3. 标记已评价（幂等核对）
     * ============================================================ */

    /**
     * 标记订单已评价。
     *
     * <p><b>为什么没有独立标记表</b>：{@code product_review.order_item_id} 已经表达"这行评过"。
     * 再建一张 {@code reviewed_orders} 等于两份真相，任一处写失败就会出现
     * "评价成功但仍显示待评价"或反过来的脏状态。
     *
     * <p>因此本接口是<b>幂等核对</b>：订单属于本人且至少有一条评价 → 200（重复调用同样 200）；
     * 尚未评价 → 409，明确告诉调用方"先提交评价"。
     */
    public Map<String, Object> markReviewed(long buyerId, Map<String, Object> body) {
        if (body == null || body.isEmpty()) {
            throw BizException.invalidParam("请求体不能为空");
        }
        for (String key : body.keySet()) {
            if (!"order_no".equals(key)) {
                throw BizException.invalidParam("不支持的字段：" + key);
            }
        }
        String orderNo = requireString(body.get("order_no"), "order_no", 32);

        int reviewed = reviewMapper.countReviewsByOrder(orderNo, buyerId);
        if (reviewed == 0) {
            // 订单不属于本人时同样是 0：这里统一 409 而不是 404，
            // 因为"订单号是否存在"在本接口也不应成为探针——文案不区分两种情况。
            throw new BizException(ErrorCode.CONFLICT, "该订单尚未评价");
        }
        Map<String, Object> result = new java.util.LinkedHashMap<>();
        result.put("orderNo", orderNo);
        result.put("reviewed", true);
        result.put("count", reviewed);
        return result;
    }

    /* ============================================================
     * 内部：校验
     * ============================================================ */

    private ReviewVO toVO(long reviewId, List<String> imgs, List<String> tags, String append) {
        ReviewMapper.ReviewRow row = reviewMapper.selectById(reviewId);
        if (row == null) {
            throw BizException.notFound("评价");
        }
        boolean anon = Boolean.TRUE.equals(row.getIsAnonymous());
        ReviewVO vo = new ReviewVO();
        vo.setId(row.getId());
        vo.setAnon(anon);
        vo.setUser(anon || row.getNickname() == null ? "" : row.getNickname());
        vo.setStars(row.getStars() == null ? 5 : row.getStars());
        vo.setText(row.getContent() == null ? "" : row.getContent());
        vo.setImgs(imgs);
        vo.setTags(tags);
        vo.setAppend(append);
        vo.setAt(Dates.minute(row.getCreatedAt()));
        return vo;
    }

    private static String requireString(Object value, String field, int max) {
        if (!(value instanceof String raw)) {
            throw BizException.invalidParam("缺少 " + field);
        }
        String trimmed = raw.trim();
        if (trimmed.isEmpty()) {
            throw BizException.invalidParam("缺少 " + field);
        }
        if (trimmed.length() > max) {
            throw BizException.invalidParam(field + " 不能超过 " + max + " 个字符");
        }
        return trimmed;
    }

    private static long requireLong(Object value, String field) {
        Long parsed = asLong(value);
        if (parsed == null || parsed <= 0) {
            throw BizException.invalidParam("缺少或非法的 " + field);
        }
        return parsed;
    }

    private static Long asLong(Object value) {
        if (value instanceof Number n) {
            return n.longValue();
        }
        if (value instanceof String s && s.trim().matches("\\d{1,18}")) {
            return Long.parseLong(s.trim());
        }
        return null;
    }

    private static int requireStars(Object value) {
        Long stars = asLong(value);
        if (stars == null || stars < 1 || stars > 5) {
            throw BizException.invalidParam("星级必须是 1–5 的整数");
        }
        return stars.intValue();
    }

    private static String requireText(Object value) {
        if (!(value instanceof String raw)) {
            throw BizException.invalidParam("缺少评价内容");
        }
        String trimmed = raw.trim();
        if (trimmed.isEmpty()) {
            throw BizException.invalidParam("评价内容不能为空");
        }
        if (trimmed.length() > MAX_TEXT) {
            throw BizException.invalidParam("评价内容不能超过 " + MAX_TEXT + " 个字符");
        }
        return trimmed;
    }

    private static String optionalText(Object value, int max, String field) {
        if (value == null) {
            return "";
        }
        if (!(value instanceof String raw)) {
            throw BizException.invalidParam(field + " 必须是字符串");
        }
        String trimmed = raw.trim();
        if (trimmed.length() > max) {
            throw BizException.invalidParam(field + " 不能超过 " + max + " 个字符");
        }
        return trimmed;
    }

    private static boolean asBoolean(Object value) {
        if (value instanceof Boolean b) {
            return b;
        }
        if (value instanceof String s) {
            return "true".equalsIgnoreCase(s) || "1".equals(s);
        }
        if (value instanceof Number n) {
            return n.intValue() != 0;
        }
        throw BizException.invalidParam("anon 必须是布尔值");
    }

    /**
     * 图片：≤9 张，必须是本人上传且 {@code scope='review'} 的素材。
     *
     * <p>用一次批量查（{@code selectByKeys}）而不是逐张查：既少往返，也让"某张不存在"
     * 与"某张不属于我"用同一份判定；顺序按请求体保留（{@code sort_no} 即提交顺序）。
     */
    private List<String> requireImgs(long userId, Object value) {
        if (value == null) {
            return List.of();
        }
        if (!(value instanceof List<?> list)) {
            throw BizException.invalidParam("imgs 必须是数组");
        }
        if (list.size() > MAX_IMGS) {
            throw BizException.invalidParam("最多上传 " + MAX_IMGS + " 张图片");
        }
        Set<String> ordered = new LinkedHashSet<>();
        for (Object o : list) {
            if (!(o instanceof String key) || key.isBlank()) {
                throw BizException.invalidParam("图片 key 必须是非空字符串");
            }
            String trimmed = key.trim();
            if (trimmed.length() > MAX_OBJECT_KEY) {
                throw BizException.invalidParam("图片 key 过长");
            }
            if (!ordered.add(trimmed)) {
                throw BizException.invalidParam("图片重复：" + trimmed);
            }
        }
        if (ordered.isEmpty()) {
            return List.of();
        }
        Map<String, MediaObjectMapper.MediaObjectRow> found = new java.util.HashMap<>();
        for (MediaObjectMapper.MediaObjectRow row : mediaMapper.selectByKeys(ordered)) {
            found.put(row.getObjectKey(), row);
        }
        for (String key : ordered) {
            MediaObjectMapper.MediaObjectRow row = found.get(key);
            if (row == null) {
                throw BizException.invalidParam("图片不存在或已删除：" + key);
            }
            if (row.getOwnerUserId() == null || row.getOwnerUserId() != userId) {
                throw BizException.invalidParam("只能使用本人上传的图片");
            }
            if (!"review".equals(row.getScope())) {
                throw BizException.invalidParam("图片必须是评价素材（scope=review）");
            }
        }
        return new ArrayList<>(ordered);
    }

    private static List<String> requireTags(Object value) {
        if (value == null) {
            return List.of();
        }
        if (!(value instanceof List<?> list)) {
            throw BizException.invalidParam("tags 必须是数组");
        }
        if (list.size() > MAX_TAGS) {
            throw BizException.invalidParam("最多选择 " + MAX_TAGS + " 个标签");
        }
        Set<String> ordered = new LinkedHashSet<>();
        for (Object o : list) {
            if (!(o instanceof String tag) || tag.isBlank()) {
                throw BizException.invalidParam("标签必须是非空字符串");
            }
            String trimmed = tag.trim();
            if (trimmed.length() > MAX_TAG_LEN) {
                throw BizException.invalidParam("标签不能超过 " + MAX_TAG_LEN + " 个字符");
            }
            if (!ordered.add(trimmed)) {
                throw BizException.invalidParam("标签重复：" + trimmed);
            }
        }
        return new ArrayList<>(ordered);
    }
}
