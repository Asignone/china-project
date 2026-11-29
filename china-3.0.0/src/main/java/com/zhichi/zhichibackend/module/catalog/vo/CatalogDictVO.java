package com.zhichi.zhichibackend.module.catalog.vo;

import lombok.Data;

import java.util.List;
import java.util.Map;

/**
 * 类目字典响应体。字段名与小程序 repositories/catalog.repository.js 的 remote 实现对齐：
 * { scenes, crafts, regions, materials, levels, vessels }。
 *
 * <p>约定：scenes / crafts / regions 的首项为 { id: "all" }，供页面作为「全部」占位，
 * 前端会通过 c.id !== 'all' 自行过滤。
 */
@Data
public class CatalogDictVO {

    private List<Scene> scenes;
    private List<Craft> crafts;
    private List<Region> regions;
    private List<MaterialGroup> materials;
    private Map<String, String> levels;
    private List<String> vessels;

    @Data
    public static class Scene {
        private String id;
        private String name;
        private String icon;
        private String desc;
        private List<String> subs;
        private List<String> hot;
        private String note;
    }

    @Data
    public static class Craft {
        private String id;
        private String name;
        private List<String> subs;
        /** 鉴定标准说明，对应 catalog_category.description */
        private String check;
    }

    @Data
    public static class Region {
        private String id;
        private String name;
        /** 产区特点 */
        private String feature;
        /** 代表品类 */
        private String sub;
    }

    @Data
    public static class MaterialGroup {
        private String key;
        private String name;
        private List<String> options;
        private String tip;
    }
}
