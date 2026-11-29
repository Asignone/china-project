package com.zhichi.zhichibackend.module.favorite.mapper;

import lombok.Data;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 收藏（{@code user_favorite}，多态：{@code target_type} + {@code target_id}）。
 *
 * <p><b>幂等由唯一索引兜底</b>：{@code uk_user_target(user_id, target_type, target_id)}。
 * 插入用 {@code INSERT IGNORE}、删除用无条件 {@code DELETE}，因此"重复收藏"与"重复取消"
 * 都不会报错，也不会产生重复行——不需要额外的状态判断，也不怕两端并发。
 *
 * <p><b>归属</b>：每条语句都带 {@code user_id}（来自已验签身份），
 * 因此收藏/取消收藏只可能作用于自己的数据。
 */
@Mapper
public interface FavoriteMapper {

    /** 我的作品收藏：按收藏时间倒序，只回 id 与时间，展示字段由作品域回填。 */
    List<FavoriteRow> selectProductIds(@Param("userId") long userId);

    /** 我的店铺收藏：按收藏时间倒序，带上店铺展示字段。 */
    List<ShopRow> selectShops(@Param("userId") long userId);

    /** 是否已收藏；返回行数。 */
    int exists(@Param("userId") long userId,
               @Param("targetType") String targetType,
               @Param("targetId") long targetId);

    /** 收藏（重复时忽略）。 */
    int insertIgnore(@Param("userId") long userId,
                     @Param("targetType") String targetType,
                     @Param("targetId") long targetId);

    /** 取消收藏（不存在时影响 0 行，调用方按幂等成功处理）。 */
    int delete(@Param("userId") long userId,
               @Param("targetType") String targetType,
               @Param("targetId") long targetId);

    /** 作品是否存在且可被收藏（校验用）。 */
    ProductRef selectProduct(@Param("id") long id);

    /** 店铺 id 解析：支持内部主键。 */
    ShopRef selectShopById(@Param("id") long id);

    /** 店铺 id 解析：支持对外编号 shop_no（前端传的是 sid）。 */
    ShopRef selectShopByNo(@Param("shopNo") String shopNo);

    @Data
    class FavoriteRow {
        private Long targetId;
        private LocalDateTime createdAt;
    }

    @Data
    class ShopRow {
        private Long id;
        private String shopNo;
        private String name;
        private String intro;
        private String levelCode;
        private String city;
        private Integer fansCount;
        private Integer yearsInBusiness;
        private String avatarUrl;
        private String themeColorFrom;
        private String themeColorTo;
        private String artisanName;
        private LocalDateTime createdAt;
    }

    @Data
    class ProductRef {
        private Long id;
        private String status;
        private LocalDateTime deletedAt;
        private Boolean shopIsTest;
    }

    @Data
    class ShopRef {
        private Long id;
        private String shopNo;
        private String status;
        private LocalDateTime deletedAt;
        private Boolean isTest;
    }
}
