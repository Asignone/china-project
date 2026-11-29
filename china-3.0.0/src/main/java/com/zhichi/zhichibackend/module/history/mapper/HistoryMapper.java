package com.zhichi.zhichibackend.module.history.mapper;

import lombok.Data;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

/**
 * 浏览足迹（{@code user_browse_history}，W6-2）。
 *
 * <p><b>表上没有 {@code (user_id, product_id)} 唯一键</b>（只有 {@code idx_user_viewed}），
 * 因此"同一作品只留最新一条"由服务层的事务内 upsert 实现：
 * 先按 (user_id, product_id) 找最近一条 → 有则更新 {@code viewed_at}，无则插入。
 * 并发下极端情况可能产生两行同作品记录（无唯一键可仲裁），读取侧按作品去重即可，
 * <b>不为此新增索引</b>——加唯一索引属表结构变更，需单独授权（W6-2 不做 DDL）。
 *
 * <p><b>归属</b>：所有写语句都带 {@code user_id}，只能作用于本人数据；
 * 删除他人记录返回影响 0 行，由服务层转成 404（不泄露存在性）。
 */
@Mapper
public interface HistoryMapper {

    /** 该用户对某作品最近的一条记录 id；无则 null。 */
    Long selectLatestId(@Param("userId") long userId, @Param("productId") long productId);

    /** 刷新浏览时间（同作品再次浏览）。 */
    int touch(@Param("id") long id, @Param("userId") long userId);

    int insert(@Param("userId") long userId, @Param("productId") long productId);

    /** 删除本人一条；他人或不存在返回 0。 */
    int deleteOwned(@Param("id") long id, @Param("userId") long userId);

    /** 清空本人足迹。 */
    int deleteAll(@Param("userId") long userId);

    /** 删除最早的 {@code limit} 条（MySQL 支持 DELETE ... ORDER BY ... LIMIT）。 */
    int deleteOldest(@Param("userId") long userId, @Param("limit") int limit);

    int countByUser(@Param("userId") long userId);

    /**
     * 隐私开关：{@code user_privacy_setting.history_enabled}。
     *
     * @return 1 开启 / 0 关闭；<b>没有该行时返回 null</b>（按开启处理，与注册默认值一致）
     */
    Integer selectHistoryEnabled(@Param("userId") long userId);

    /** 作品是否存在且未被硬删（软删的作品不再记录足迹）。 */
    ProductRef selectProduct(@Param("id") long id);

    /**
     * 本人足迹列表（按浏览时间倒序）。
     *
     * <p>作品信息实时联查而不是快照：足迹是"我最近看过什么"，作品改名/换图后
     * 这里应跟着变；软删的作品不展示（列表里给出已删作品的标题没有意义）。
     */
    List<HistoryRow> selectByUser(@Param("userId") long userId, @Param("limit") int limit);

    @Data
    class ProductRef {
        private Long id;
        private String status;
        private java.time.LocalDateTime deletedAt;
    }

    @Data
    class HistoryRow {
        private Long id;
        private Long productId;
        private String title;
        private java.math.BigDecimal price;
        private String cover;
        private String hueFrom;
        private String hueTo;
        private String shopName;
        private java.time.LocalDateTime viewedAt;
    }
}
