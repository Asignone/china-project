package com.zhichi.zhichibackend.module.shop.mapper;

import lombok.Data;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

/**
 * 店铺写模型（P1）。
 *
 * <p>与 {@link ShopMapper}（C 端聚合读）分开：写模型只碰 {@code shop} 的四个白名单字段
 * 与 {@code shop_profile_media}，不参与任何展示聚合，避免"改资料"牵连一堆子查询。
 *
 * <p><b>不提供</b> {@code update status/level_code/owner_user_id} 的方法：
 * 状态与等级属平台权限，资料接口不接受这些字段（服务层对未知字段直接 400）。
 */
@Mapper
public interface ShopWriteMapper {

    /** 按对外编号取内部 id；只认未软删的店铺。 */
    Long selectIdByNo(@Param("shopNo") String shopNo);

    /** 按内部 id 取内部 id（数字型 sid 兼容）。 */
    Long selectIdById(@Param("id") long id);

    /** 店铺基础资料（管理端读，含 is_test：店主必须能管理自己的测试店）。 */
    BasicRow selectBasic(@Param("shopId") long shopId);

    /** 公开展示用：仅 active 且非测试店。 */
    BasicRow selectPublicBasic(@Param("shopId") long shopId);

    List<MediaRow> selectMedia(@Param("shopId") long shopId);

    /**
     * 白名单字段更新；{@code null} 表示"不改这一列"。
     *
     * <p>{@code foundedYearProvided} 单独存在的原因：{@code founded_year} 是唯一可空的白名单列，
     * "不传" 与 "显式传 null 清空" 必须区分，否则用户无法删掉错误的创立年份。
     */
    int updateBasic(@Param("shopId") long shopId,
                    @Param("name") String name,
                    @Param("intro") String intro,
                    @Param("city") String city,
                    @Param("foundedYear") Integer foundedYear,
                    @Param("foundedYearProvided") boolean foundedYearProvided);

    /** 按素材类型整体替换前的清理。 */
    int deleteMediaByType(@Param("shopId") long shopId, @Param("mediaType") String mediaType);

    int insertMedia(MediaInsert row);

    @Data
    class BasicRow {
        private Long id;
        private String shopNo;
        private String name;
        private String intro;
        private String city;
        private Integer foundedYear;
        private String status;
        private Boolean isTest;
        private String memberRole;
    }

    @Data
    class MediaRow {
        private Long id;
        private String mediaType;
        private String objectKey;
        private String posterKey;
        private Integer durationSeconds;
        private Integer sortNo;
    }

    @Data
    class MediaInsert {
        private Long shopId;
        private String mediaType;
        private String objectKey;
        private String posterKey;
        private Integer durationSeconds;
        private Integer sortNo;
    }
}
