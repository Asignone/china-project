package com.zhichi.zhichibackend.module.product.service;

import com.zhichi.zhichibackend.common.api.PageResult;
import com.zhichi.zhichibackend.common.constant.ShopLevels;
import com.zhichi.zhichibackend.common.exception.BizException;
import com.zhichi.zhichibackend.common.exception.ErrorCode;
import com.zhichi.zhichibackend.common.util.Dates;
import com.zhichi.zhichibackend.config.ContentProperties;
import com.zhichi.zhichibackend.module.media.service.MediaUrlResolver;
import com.zhichi.zhichibackend.module.product.dto.ProductQuery;
import com.zhichi.zhichibackend.module.product.mapper.ProductQueryMapper;
import com.zhichi.zhichibackend.module.product.vo.ProductVO;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

/**
 * 作品查询服务。
 *
 * <p>只做「读 + 组装」：价格、库存、上下架状态一律来自 MySQL，
 * 不接受前端传入的任何业务数值参与结果判定。
 */
@Service
public class ProductQueryService {

    /** 上架状态码：product.status */
    private static final String STATUS_ON_SALE = "on_sale";

    private final ProductQueryMapper productMapper;
    private final ContentProperties contentProperties;
    private final MediaUrlResolver urlResolver;

    public ProductQueryService(ProductQueryMapper productMapper, ContentProperties contentProperties,
                               MediaUrlResolver urlResolver) {
        this.productMapper = productMapper;
        this.contentProperties = contentProperties;
        this.urlResolver = urlResolver;
    }

    /**
     * 是否允许直接访问测试店铺作品（{@code zhichi.content.allow-test-direct-access}）。
     *
     * <p>只影响**详情/相似/相关**这类"按 id 直取"的路径；列表恒排除，不读本开关（方案 §6.4）。
     */
    private boolean allowTestDirectAccess() {
        return contentProperties.isAllowTestDirectAccess();
    }

    /* ============================================================
     * 列表
     * ============================================================ */

    public PageResult<ProductVO> list(ProductQuery query) {
        long total = productMapper.countPage(query);
        if (total == 0) {
            return PageResult.of(List.of(), 0, query.getPage(), query.getPageSize());
        }
        List<ProductQueryMapper.ProductRow> rows =
                productMapper.selectPage(query, query.offset(), query.getPageSize());
        return PageResult.of(assemble(rows, false), total, query.getPage(), query.getPageSize());
    }

    /* ============================================================
     * 详情
     * ============================================================ */

    public ProductVO detail(Long id) {
        // includeTest=true 时 SQL 才允许命中测试店铺作品；开关关闭时测试作品按"不存在"返回 404
        ProductQueryMapper.ProductRow row = productMapper.selectDetail(id, allowTestDirectAccess());
        if (row == null) {
            throw BizException.notFound("作品");
        }
        if (!STATUS_ON_SALE.equals(row.getStatus())) {
            throw new BizException(ErrorCode.GONE, "作品已下架");
        }
        List<ProductVO> list = assemble(List.of(row), true);
        return list.get(0);
    }

    /* ============================================================
     * 相似推荐
     * ============================================================ */

    public List<ProductVO> similar(List<Long> baseIds, List<Long> excludeIds, int limit) {
        List<Long> bases = baseIds == null ? List.of() : baseIds;
        List<Long> excludes = excludeIds == null ? List.of() : excludeIds;

        List<Long> sceneIds = new ArrayList<>();
        List<Long> craftIds = new ArrayList<>();
        if (!bases.isEmpty()) {
            for (ProductQueryMapper.IdPairRow pair : productMapper.selectSceneCraftByIds(bases)) {
                if (pair.getSceneId() != null && !sceneIds.contains(pair.getSceneId())) {
                    sceneIds.add(pair.getSceneId());
                }
                if (pair.getCraftId() != null && !craftIds.contains(pair.getCraftId())) {
                    craftIds.add(pair.getCraftId());
                }
            }
        }

        int safeLimit = Math.min(20, Math.max(1, limit));
        List<ProductQueryMapper.ProductRow> rows =
                productMapper.selectSimilar(sceneIds, craftIds, excludes, safeLimit, allowTestDirectAccess());
        return assemble(rows, false);
    }

    public List<ProductVO> related(Long id, int limit) {
        return similar(List.of(id), List.of(id), limit);
    }

    /**
     * 按 id 批量取作品（收藏夹 / 购物车回填展示用）。
     *
     * <p>与 {@link #detail(Long)} 的关键差别：<b>不</b>因上下架抛 410，下架作品照样返回
     * （收藏夹要能展示"已下架"的历史收藏）。返回顺序由调用方决定，本方法不保证入参顺序。
     *
     * @param ids 作品 id；空集合直接返回空列表，不发 SQL
     */
    public List<ProductVO> listByIds(List<Long> ids) {
        if (ids == null || ids.isEmpty()) {
            return List.of();
        }
        List<ProductQueryMapper.ProductRow> rows = productMapper.selectByIds(ids);
        return assemble(rows, false);
    }

    /* ============================================================
     * 组装
     * ============================================================ */

    private List<ProductVO> assemble(List<ProductQueryMapper.ProductRow> rows, boolean detail) {
        if (rows == null || rows.isEmpty()) {
            return List.of();
        }
        List<Long> ids = rows.stream().map(ProductQueryMapper.ProductRow::getId).collect(Collectors.toList());

        Map<Long, List<String>> vesselMap = groupNames(productMapper.selectVessels(ids));
        Map<Long, List<String>> tagMap = groupNames(productMapper.selectTags(ids));
        Map<Long, List<ProductQueryMapper.AttrRow>> attrMap = productMapper.selectAttributes(ids).stream()
                .collect(Collectors.groupingBy(ProductQueryMapper.AttrRow::getProductId));

        Map<Long, List<ProductQueryMapper.MediaRow>> mediaMap = detail
                ? productMapper.selectMedia(ids, null).stream()
                        .collect(Collectors.groupingBy(ProductQueryMapper.MediaRow::getProductId))
                : Map.of();

        List<ProductVO> result = new ArrayList<>(rows.size());
        for (ProductQueryMapper.ProductRow row : rows) {
            result.add(toVO(row, vesselMap, tagMap, attrMap, mediaMap, detail));
        }
        return result;
    }

    private Map<Long, List<String>> groupNames(List<?> rows) {
        Map<Long, List<String>> map = new HashMap<>();
        for (Object o : rows) {
            if (o instanceof ProductQueryMapper.VesselRow v) {
                map.computeIfAbsent(v.getProductId(), k -> new ArrayList<>()).add(v.getName());
            } else if (o instanceof ProductQueryMapper.TagRow t) {
                map.computeIfAbsent(t.getProductId(), k -> new ArrayList<>()).add(t.getName());
            }
        }
        return map;
    }

    private ProductVO toVO(ProductQueryMapper.ProductRow row,
                           Map<Long, List<String>> vesselMap,
                           Map<Long, List<String>> tagMap,
                           Map<Long, List<ProductQueryMapper.AttrRow>> attrMap,
                           Map<Long, List<ProductQueryMapper.MediaRow>> mediaMap,
                           boolean detail) {
        ProductVO vo = new ProductVO();
        vo.setId(row.getId());
        vo.setProductNo(row.getProductNo());
        vo.setTitle(row.getTitle());
        vo.setScene(row.getSceneCode());
        vo.setCraft(row.getCraftCode());
        vo.setCraftSub(row.getCraftSubName());
        vo.setRegion(row.getRegionCode());
        vo.setSub(vesselMap.getOrDefault(row.getId(), List.of()));
        vo.setPrice(row.getPrice());
        vo.setOriginal(row.getOriginalPrice());
        vo.setLevel(row.getLevelCode());
        vo.setHue(List.of(
                row.getThemeColorFrom() == null ? "" : row.getThemeColorFrom(),
                row.getThemeColorTo() == null ? "" : row.getThemeColorTo()));
        vo.setCover(urlResolver.toUrl(row.getCoverKey()));
        vo.setTags(tagMap.getOrDefault(row.getId(), List.of()));
        vo.setDesc(row.getDescription() == null ? "" : row.getDescription());

        ProductVO.Artisan artisan = new ProductVO.Artisan();
        artisan.setName(row.getArtisanName() == null ? "" : row.getArtisanName());
        artisan.setYears(row.getYearsInBusiness());
        artisan.setCity(row.getShopCity() == null ? "" : row.getShopCity());
        artisan.setRate(row.getGoodRate());
        vo.setArtisan(artisan);

        fillAttributes(vo, attrMap.getOrDefault(row.getId(), List.of()));

        vo.setShopId(row.getShopNo() == null ? "" : row.getShopNo());
        vo.setStockMode(row.getStockMode());
        vo.setInventory(row.getInventory());
        vo.setSalesCount(row.getSalesCount());
        vo.setSizeNote(row.getSizeNote() == null ? "" : row.getSizeNote());
        vo.setPublishedAt(Dates.minute(row.getPublishedAt()));

        ProductVO.ShopBrief brief = new ProductVO.ShopBrief();
        brief.setSid(row.getShopNo() == null ? "" : row.getShopNo());
        brief.setShopName(row.getShopName() == null ? "" : row.getShopName());
        brief.setArtisan(artisan.getName());
        brief.setLevel(row.getLevelCode());
        brief.setLevelText(ShopLevels.text(row.getLevelCode()));
        brief.setCity(artisan.getCity());
        brief.setCert(ShopLevels.cert(row.getLevelCode()));
        vo.setShop(brief);

        if (detail) {
            fillMedia(vo, mediaMap.getOrDefault(row.getId(), List.of()), row);
        } else {
            vo.setGallery(List.of());
            vo.setIntroImgs(List.of());
            vo.setVideo(null);
        }
        return vo;
    }

    private void fillAttributes(ProductVO vo, List<ProductQueryMapper.AttrRow> attrs) {
        Map<String, String> spec = new LinkedHashMap<>();
        ProductVO.Material material = new ProductVO.Material();
        for (ProductQueryMapper.AttrRow attr : attrs) {
            if ("spec".equals(attr.getAttributeGroup())) {
                spec.put(attr.getAttributeName(), attr.getAttributeValue());
                continue;
            }
            if (!"material".equals(attr.getAttributeGroup())) {
                continue;
            }
            switch (attr.getAttributeName()) {
                case "胎质" -> material.setBody(attr.getAttributeValue());
                case "烧成方式" -> material.setFiring(attr.getAttributeValue());
                case "釉面质感" -> material.setSurface(attr.getAttributeValue());
                case "色釉成分" -> material.setPigment(attr.getAttributeValue());
                default -> {
                    // 后续新增的材质维度先不映射，避免静默丢字段
                }
            }
        }
        vo.setSpec(spec);
        vo.setMaterial(material);
    }

    /**
     * 组装媒体：库里存的是 object_key（相对 key 或历史外链），这里统一经
     * {@link MediaUrlResolver} 转成前端可直接渲染的地址。
     *
     * <p><b>为什么必须在这一层转</b>：历史数据（unsplash 等）本身就是完整 URL，前端一直能显示；
     * P1 之后匠人上传的图片存的是 {@code shops/{id}/products/...png} 这类相对 key，
     * 若原样下发，小程序 {@code <image src="shops/19/...">} 会被当成包内相对路径 → 404。
     * 管理端（{@code ProductManageService}）早已按此转换，C 端此前漏了。
     */
    private void fillMedia(ProductVO vo, List<ProductQueryMapper.MediaRow> media,
                           ProductQueryMapper.ProductRow row) {
        List<String> gallery = new ArrayList<>();
        List<String> intro = new ArrayList<>();
        ProductVO.Video video = null;
        String cover = null;

        for (ProductQueryMapper.MediaRow m : media) {
            String role = m.getMediaRole() == null ? "" : m.getMediaRole();
            switch (role) {
                case "cover" -> {
                    if (cover == null) {
                        cover = urlResolver.toUrl(m.getObjectKey());
                    }
                }
                case "gallery" -> gallery.add(urlResolver.toUrl(m.getObjectKey()));
                case "intro" -> intro.add(urlResolver.toUrl(m.getObjectKey()));
                case "video" -> {
                    if (video == null) {
                        video = new ProductVO.Video();
                        video.setUrl(urlResolver.toUrl(m.getObjectKey()));
                        video.setPoster(urlResolver.toUrl(m.getPosterKey()));
                        video.setTitle(row.getTitle());
                        video.setDuration(formatDuration(m.getDurationSeconds()));
                    }
                }
                default -> {
                    // 未知媒体角色忽略
                }
            }
        }

        if (cover != null) {
            vo.setCover(cover);
        }
        // 没有画廊图时用封面兜底，保证详情页至少有 1 张图
        if (gallery.isEmpty() && vo.getCover() != null && !vo.getCover().isEmpty()) {
            gallery.add(vo.getCover());
        }
        vo.setGallery(gallery);
        vo.setIntroImgs(intro);
        vo.setVideo(video);
    }

    private String formatDuration(Integer seconds) {
        if (seconds == null || seconds <= 0) {
            return "";
        }
        return String.format("%02d:%02d", seconds / 60, seconds % 60);
    }

    /** 供其它模块复用的去重工具 */
    public static List<Long> parseIds(String raw) {
        if (raw == null || raw.isBlank()) {
            return List.of();
        }
        return java.util.Arrays.stream(raw.split(","))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .map(s -> {
                    try {
                        return Long.valueOf(s);
                    } catch (NumberFormatException e) {
                        return null;
                    }
                })
                .filter(Objects::nonNull)
                .distinct()
                .collect(Collectors.toList());
    }
}
