package com.zhichi.zhichibackend.module.catalog.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 类目字典（场景 / 器形 / 工艺 / 工艺细分 / 产区 共用一张表，用 category_type 区分）。
 */
@Data
@TableName("catalog_category")
public class CatalogCategory {

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 对外稳定编码，如 tea / teapot / jingdezhen */
    private String categoryCode;

    private Long parentId;

    /** scene / vessel / craft / craft_sub / region */
    private String categoryType;

    private String name;

    private Integer sortNo;

    private Boolean enabled;

    /** 场景作副标题、工艺作鉴定标准说明、产区作「特点｜细分」 */
    private String description;

    private String icon;

    private LocalDateTime createdAt;

    private LocalDateTime updatedAt;
}
