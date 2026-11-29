package com.zhichi.zhichibackend.module.admin.mapper;

import lombok.Data;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 平台后台 · 商品类目字典（{@code catalog_category}）数据访问。
 *
 * <p><b>这张表既是"字典"也是"外键目标"</b>：{@code product.scene_id/craft_id/craft_sub_id/region_id}、
 * {@code product_vessel.category_id}、{@code shop.region_id}、{@code shop_application_scene} 都指向它。
 * 因此：
 * <ul>
 *   <li>写操作只允许改展示名、排序、启用状态、描述与图标——不提供"换类型"（换 type 会让既有外键语义错位）；</li>
 *   <li>删除<b>先数引用</b>：有子类目或已被引用一律 409，并提示"改为停用"。
 *       仅靠数据库 RESTRICT 报错会让管理员看到一句英文外键错误，无法判断该怎么处理。</li>
 * </ul>
 */
@Mapper
public interface AdminCategoryMapper {

    List<Row> selectAll();

    Row selectById(@Param("id") long id);

    Row selectByCode(@Param("code") String code);

    /** 该类目被作品/店铺/入驻申请引用的总次数（任一 > 0 即不可删）。 */
    long countReferences(@Param("id") long id);

    long countChildren(@Param("id") long id);

    int maxSortNo(@Param("type") String type);

    int insert(Row row);

    int update(@Param("id") long id,
               @Param("name") String name,
               @Param("sortNo") Integer sortNo,
               @Param("enabled") Boolean enabled,
               @Param("description") String description,
               @Param("icon") String icon);

    int updateEnabled(@Param("id") long id, @Param("enabled") boolean enabled);

    int delete(@Param("id") long id);

    @Data
    class Row {
        private Long id;
        private String categoryCode;
        private Long parentId;
        /** scene / craft / craft_sub / region / vessel */
        private String categoryType;
        private String name;
        private Integer sortNo;
        private Boolean enabled;
        private String description;
        private String icon;
        private LocalDateTime createdAt;
        private LocalDateTime updatedAt;
        /** 直接子类目数（列表展示用） */
        private Long childCount;
        /** 被引用次数（列表展示用；>0 时删除按钮禁用） */
        private Long refCount;
    }
}
