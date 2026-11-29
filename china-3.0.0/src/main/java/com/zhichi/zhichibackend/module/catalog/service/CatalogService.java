package com.zhichi.zhichibackend.module.catalog.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.zhichi.zhichibackend.common.constant.ShopLevels;
import com.zhichi.zhichibackend.module.catalog.entity.CatalogCategory;
import com.zhichi.zhichibackend.module.catalog.mapper.CatalogCategoryMapper;
import com.zhichi.zhichibackend.module.catalog.vo.CatalogDictVO;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * 类目字典查询。
 *
 * <p>所有层级都来自 catalog_category 一张表，按 category_type 区分：
 * scene 场景 / vessel 器形 / craft 工艺 / craft_sub 工艺细分 / region 产区。
 */
@Service
public class CatalogService {

    /** 材质分组的展示顺序与 key 映射：属性名（库中值）→ 前端字段名 */
    private static final Map<String, String> MATERIAL_KEY = new LinkedHashMap<>();
    private static final Map<String, String> MATERIAL_TIP = new LinkedHashMap<>();

    static {
        MATERIAL_KEY.put("胎质", "body");
        MATERIAL_KEY.put("烧成方式", "firing");
        MATERIAL_KEY.put("釉面质感", "surface");
        MATERIAL_KEY.put("色釉成分", "pigment");

        MATERIAL_TIP.put("胎质", "瓷>细腻透光，陶>粗犷透气");
        MATERIAL_TIP.put("烧成方式", "柴窑有落灰釉与火痕，溢价极高");
        MATERIAL_TIP.put("釉面质感", "哑光配新中式，亮光配现代");
        MATERIAL_TIP.put("色釉成分", "原矿提供产地溯源");
    }

    private final CatalogCategoryMapper categoryMapper;

    public CatalogService(CatalogCategoryMapper categoryMapper) {
        this.categoryMapper = categoryMapper;
    }

    /**
     * 完整字典。前端一次拉取后会话内缓存。
     */
    public CatalogDictVO dict() {
        List<CatalogCategory> all = categoryMapper.selectList(
                Wrappers.<CatalogCategory>lambdaQuery()
                        .eq(CatalogCategory::getEnabled, true)
                        .orderByAsc(CatalogCategory::getSortNo)
                        .orderByAsc(CatalogCategory::getId));

        Map<String, List<CatalogCategory>> byType = all.stream()
                .collect(Collectors.groupingBy(CatalogCategory::getCategoryType,
                        LinkedHashMap::new, Collectors.toList()));

        CatalogDictVO vo = new CatalogDictVO();
        vo.setScenes(buildScenes(byType));
        vo.setCrafts(buildCrafts(byType));
        vo.setRegions(buildRegions(byType));
        vo.setMaterials(buildMaterials());
        vo.setLevels(new LinkedHashMap<>(ShopLevels.all()));
        vo.setVessels(byType.getOrDefault("vessel", List.of()).stream()
                .map(CatalogCategory::getName)
                .collect(Collectors.toList()));
        return vo;
    }

    private List<CatalogDictVO.Scene> buildScenes(Map<String, List<CatalogCategory>> byType) {
        List<CatalogCategory> vessels = byType.getOrDefault("vessel", List.of());

        CatalogDictVO.Scene allScene = new CatalogDictVO.Scene();
        allScene.setId("all");
        allScene.setName("全部");
        allScene.setIcon("✦");
        allScene.setDesc("执瓷全部手作");
        allScene.setSubs(List.of("全部"));
        allScene.setHot(List.of());
        allScene.setNote("");
        List<CatalogDictVO.Scene> result = new ArrayList<>();
        result.add(allScene);

        for (CatalogCategory c : byType.getOrDefault("scene", List.of())) {
            CatalogDictVO.Scene s = new CatalogDictVO.Scene();
            s.setId(c.getCategoryCode());
            s.setName(c.getName());
            s.setIcon(c.getIcon() == null ? "" : c.getIcon());
            s.setDesc(c.getDescription() == null ? "" : c.getDescription());
            s.setSubs(vessels.stream()
                    .filter(v -> c.getId().equals(v.getParentId()))
                    .map(CatalogCategory::getName)
                    .collect(Collectors.toList()));
            s.setHot(List.of());
            s.setNote("");
            result.add(s);
        }
        return result;
    }

    private List<CatalogDictVO.Craft> buildCrafts(Map<String, List<CatalogCategory>> byType) {
        List<CatalogCategory> subs = byType.getOrDefault("craft_sub", List.of());

        CatalogDictVO.Craft allCraft = new CatalogDictVO.Craft();
        allCraft.setId("all");
        allCraft.setName("全部工艺");
        allCraft.setSubs(List.of());
        allCraft.setCheck("");
        List<CatalogDictVO.Craft> result = new ArrayList<>();
        result.add(allCraft);

        for (CatalogCategory c : byType.getOrDefault("craft", List.of())) {
            CatalogDictVO.Craft craft = new CatalogDictVO.Craft();
            craft.setId(c.getCategoryCode());
            craft.setName(c.getName());
            craft.setSubs(subs.stream()
                    .filter(v -> c.getId().equals(v.getParentId()))
                    .map(CatalogCategory::getName)
                    .collect(Collectors.toList()));
            craft.setCheck(c.getDescription() == null ? "" : c.getDescription());
            result.add(craft);
        }
        return result;
    }

    private List<CatalogDictVO.Region> buildRegions(Map<String, List<CatalogCategory>> byType) {
        CatalogDictVO.Region allRegion = new CatalogDictVO.Region();
        allRegion.setId("all");
        allRegion.setName("全部产区");
        allRegion.setFeature("");
        allRegion.setSub("");
        List<CatalogDictVO.Region> result = new ArrayList<>();
        result.add(allRegion);

        for (CatalogCategory c : byType.getOrDefault("region", List.of())) {
            CatalogDictVO.Region r = new CatalogDictVO.Region();
            r.setId(c.getCategoryCode());
            r.setName(c.getName());
            // 库中格式：「特点｜代表品类」
            String desc = c.getDescription() == null ? "" : c.getDescription();
            String[] parts = desc.split("｜", 2);
            r.setFeature(parts.length > 0 ? parts[0] : "");
            r.setSub(parts.length > 1 ? parts[1] : "");
            result.add(r);
        }
        return result;
    }

    private List<CatalogDictVO.MaterialGroup> buildMaterials() {
        Map<String, List<String>> grouped = new LinkedHashMap<>();
        for (CatalogCategoryMapper.MaterialOption opt : categoryMapper.selectMaterialOptions()) {
            grouped.computeIfAbsent(opt.getName(), k -> new ArrayList<>()).add(opt.getValue());
        }

        List<CatalogDictVO.MaterialGroup> result = new ArrayList<>();
        for (Map.Entry<String, String> entry : MATERIAL_KEY.entrySet()) {
            String attrName = entry.getKey();
            List<String> options = grouped.get(attrName);
            if (options == null || options.isEmpty()) {
                continue;
            }
            CatalogDictVO.MaterialGroup g = new CatalogDictVO.MaterialGroup();
            g.setKey(entry.getValue());
            g.setName(attrName);
            g.setOptions(options);
            g.setTip(MATERIAL_TIP.getOrDefault(attrName, ""));
            result.add(g);
        }
        return result;
    }
}
