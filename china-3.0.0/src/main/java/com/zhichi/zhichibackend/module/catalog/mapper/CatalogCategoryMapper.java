package com.zhichi.zhichibackend.module.catalog.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.zhichi.zhichibackend.module.catalog.entity.CatalogCategory;
import lombok.Data;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Select;

import java.util.List;

@Mapper
public interface CatalogCategoryMapper extends BaseMapper<CatalogCategory> {

    /**
     * 材质与烧成的可选值：直接取作品属性表里已落库的取值，
     * 不在代码里另写一份枚举，避免与真实数据漂移。
     */
    @Select("""
            SELECT DISTINCT attribute_name AS name, attribute_value AS value
            FROM product_attribute
            WHERE attribute_group = 'material' AND attribute_value <> ''
            ORDER BY attribute_name, attribute_value
            """)
    List<MaterialOption> selectMaterialOptions();

    @Data
    class MaterialOption {
        private String name;
        private String value;
    }
}
