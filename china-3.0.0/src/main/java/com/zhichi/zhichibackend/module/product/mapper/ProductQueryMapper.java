package com.zhichi.zhichibackend.module.product.mapper;

import com.zhichi.zhichibackend.module.product.dto.ProductQuery;
import lombok.Data;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 作品查询（读模型）。
 *
 * <p>全部为只读查询，SQL 集中在 resources/mapper/ProductQueryMapper.xml，
 * 便于 DBA / 后端共同 review 执行计划。
 * 关联一律走内部主键（product.id / shop_id / catalog_category.id），
 * 不使用匠人姓名或数组下标做业务关联。
 */
@Mapper
public interface ProductQueryMapper {

    List<ProductRow> selectPage(@Param("q") ProductQuery q,
                                @Param("offset") int offset,
                                @Param("limit") int limit);

    long countPage(@Param("q") ProductQuery q);

    /**
     * 作品详情。
     *
     * @param includeTest 是否允许命中 {@code shop.is_test=1} 的作品（仅 dev 直访开关为 true 时）
     */
    ProductRow selectDetail(@Param("id") Long id, @Param("includeTest") boolean includeTest);

    /**
     * 相似推荐。
     *
     * @param includeTest 是否允许把测试店铺作品纳入推荐（与详情同源开关）
     */
    List<ProductRow> selectSimilar(@Param("sceneIds") List<Long> sceneIds,
                                   @Param("craftIds") List<Long> craftIds,
                                   @Param("excludeIds") List<Long> excludeIds,
                                   @Param("limit") int limit,
                                   @Param("includeTest") boolean includeTest);

    List<IdPairRow> selectSceneCraftByIds(@Param("ids") List<Long> ids);

    /**
     * 按 id 批量取作品（收藏 / 购物车等"按 id 回填展示"的场景）。
     *
     * <p>与 {@link #selectDetail} 的区别：<b>不</b>过滤上下架状态——收藏夹里的作品下架后
     * 仍要能展示（用户需要看到自己收藏过什么），是否可购买由调用方按 {@code status} 判定。
     * 恒排除 {@code shop.is_test=1} 与软删作品，与列表口径一致。
     */
    List<ProductRow> selectByIds(@Param("ids") List<Long> ids);

    List<MediaRow> selectMedia(@Param("ids") List<Long> productIds, @Param("roles") List<String> roles);

    List<TagRow> selectTags(@Param("ids") List<Long> productIds);

    List<VesselRow> selectVessels(@Param("ids") List<Long> productIds);

    List<AttrRow> selectAttributes(@Param("ids") List<Long> productIds);

    /* ============================================================
     * 行对象
     * ============================================================ */

    @Data
    class ProductRow {
        private Long id;
        private String productNo;
        private Long shopId;
        private String title;
        private String description;
        private BigDecimal price;
        private BigDecimal originalPrice;
        private String themeColorFrom;
        private String themeColorTo;
        private String stockMode;
        private Integer inventory;
        private Integer salesCount;
        private String status;
        private String sizeNote;
        private LocalDateTime publishedAt;
        private LocalDateTime createdAt;

        private String sceneCode;
        private String craftCode;
        private String craftSubName;
        private String regionCode;
        private String regionName;

        private String shopNo;
        private String shopName;
        private String levelCode;
        private String shopCity;
        private String shopIntro;
        private Integer fansCount;
        private Integer foundedYear;
        private Integer yearsInBusiness;
        private BigDecimal goodRate;
        private String artisanName;

        private String coverKey;
        /** 相似推荐打分（仅 selectSimilar 有值） */
        private Integer score;
    }

    @Data
    class MediaRow {
        private Long productId;
        private String mediaType;
        private String mediaRole;
        private String objectKey;
        private String posterKey;
        private Integer durationSeconds;
        private Integer sortNo;
    }

    @Data
    class TagRow {
        private Long productId;
        private String name;
    }

    @Data
    class VesselRow {
        private Long productId;
        private String name;
    }

    @Data
    class AttrRow {
        private Long productId;
        private String attributeGroup;
        private String attributeName;
        private String attributeValue;
    }

    @Data
    class IdPairRow {
        private Long id;
        private Long sceneId;
        private Long craftId;
    }
}
