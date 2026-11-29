package com.zhichi.zhichibackend.module.history.service;

import com.zhichi.zhichibackend.common.exception.BizException;
import com.zhichi.zhichibackend.module.history.mapper.HistoryMapper;
import com.zhichi.zhichibackend.module.history.vo.HistoryVO;
import com.zhichi.zhichibackend.module.media.service.MediaUrlResolver;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 浏览足迹写服务（W6-2）。
 *
 * <p><b>隐私开关优先</b>：{@code user_privacy_setting.history_enabled = 0} 时<b>不写库</b>，
 * 返回 {@code false}（前端据此知道"没记录"）。这条判断放在服务端而不是只靠前端：
 * 前端 storage 里的开关可以被清掉，服务端不判就等于没有开关。
 *
 * <p><b>容量上限</b>：单用户最多 {@value #MAX_ENTRIES} 条，超出后删最早的一条。
 * 足迹是高频写入（每次进详情页），不设上限会让这张表无限膨胀。
 *
 * <p><b>不写审计</b>：足迹属于用户私有行为数据，既不是资金动作也不是权限动作，
 * 写进 {@code admin_operation_log} 反而会污染后台审计（该表的语义是"管理端操作"）。
 */
@Service
public class HistoryService {

    private static final Logger log = LoggerFactory.getLogger(HistoryService.class);

    /** 单用户足迹上限（超出删最早）。 */
    static final int MAX_ENTRIES = 200;

    /** 列表默认返回条数。 */
    private static final int DEFAULT_LIST_LIMIT = 60;

    private static final Set<String> ALLOWED_KEYS = Set.of("product_id");

    private final HistoryMapper mapper;
    private final MediaUrlResolver urlResolver;

    public HistoryService(HistoryMapper mapper, MediaUrlResolver urlResolver) {
        this.mapper = mapper;
        this.urlResolver = urlResolver;
    }

    /**
     * 记录一次浏览。
     *
     * @return true = 已记录；false = 隐私开关关闭，未记录
     */
    @Transactional
    public boolean record(long userId, Map<String, Object> body) {
        if (body != null) {
            for (String key : body.keySet()) {
                if (!ALLOWED_KEYS.contains(key)) {
                    throw BizException.invalidParam("不支持的字段：" + key);
                }
            }
        }
        long productId = requireId(body == null ? null : body.get("product_id"), "product_id");

        Integer enabled = mapper.selectHistoryEnabled(userId);
        if (enabled != null && enabled == 0) {
            log.debug("足迹未记录：隐私开关关闭 userId={}", userId);
            return false;
        }

        HistoryMapper.ProductRef product = mapper.selectProduct(productId);
        if (product == null || product.getDeletedAt() != null) {
            throw BizException.notFound("作品");
        }

        Long latestId = mapper.selectLatestId(userId, productId);
        if (latestId != null) {
            mapper.touch(latestId, userId);
        } else {
            mapper.insert(userId, productId);
        }

        int count = mapper.countByUser(userId);
        if (count > MAX_ENTRIES) {
            mapper.deleteOldest(userId, count - MAX_ENTRIES);
        }
        return true;
    }

    /** 删除本人一条；不存在 / 不是本人的 → 404（不泄露存在性）。 */
    @Transactional
    public void remove(long userId, String rawId) {
        long id;
        try {
            id = Long.parseLong(rawId);
        } catch (NumberFormatException e) {
            throw BizException.notFound("足迹");
        }
        if (mapper.deleteOwned(id, userId) == 0) {
            throw BizException.notFound("足迹");
        }
    }

    /** 清空本人足迹；本就为空也返回成功（幂等）。 */
    @Transactional
    public void clear(long userId) {
        int removed = mapper.deleteAll(userId);
        log.info("足迹清空 userId={} removed={}", userId, removed);
    }

    /**
     * 本人足迹列表。
     *
     * <p>受隐私开关影响的方式与写入不同：<b>开关关闭也照常返回历史记录</b>。
     * 理由是该开关的语义是"不再记录新的浏览"，不是"抹掉已经存在的记录"；
     * 若关闭后返回空数组，用户会以为数据被删了。
     *
     * @param limit 最多返回条数（服务端夹在 1–200，超出即按 200）
     */
    public List<HistoryVO> list(long userId, int limit) {
        int safeLimit = Math.min(MAX_ENTRIES, Math.max(1, limit <= 0 ? DEFAULT_LIST_LIMIT : limit));
        List<HistoryMapper.HistoryRow> rows = mapper.selectByUser(userId, safeLimit);
        List<HistoryVO> result = new ArrayList<>(rows.size());
        for (HistoryMapper.HistoryRow row : rows) {
            HistoryVO vo = new HistoryVO();
            vo.setId(String.valueOf(row.getId()));
            vo.setProductId(row.getProductId() == null ? null : String.valueOf(row.getProductId()));
            vo.setTitle(row.getTitle());
            vo.setPrice(row.getPrice() == null ? "" : row.getPrice().toPlainString());
            // 库里存 objectKey，前端要的是可渲染地址（否则历史页封面 404）
            vo.setCover(urlResolver.toUrl(row.getCover()));
            vo.setHueFrom(row.getHueFrom() == null ? "" : row.getHueFrom());
            vo.setHueTo(row.getHueTo() == null ? "" : row.getHueTo());
            vo.setArtisan(row.getShopName() == null ? "" : row.getShopName());
            if (row.getViewedAt() != null) {
                vo.setViewedAt(row.getViewedAt().toString());
                vo.setAt(row.getViewedAt()
                        .atZone(ZoneId.systemDefault()).toInstant().toEpochMilli());
            }
            result.add(vo);
        }
        return result;
    }

    private static long requireId(Object value, String field) {
        if (value == null) {
            throw BizException.invalidParam("缺少 " + field);
        }
        try {
            long id = value instanceof Number n ? n.longValue() : Long.parseLong(String.valueOf(value).trim());
            if (id <= 0) {
                throw BizException.invalidParam(field + " 必须为正整数");
            }
            return id;
        } catch (NumberFormatException e) {
            throw BizException.invalidParam(field + " 必须为正整数");
        }
    }
}
