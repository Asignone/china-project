package com.zhichi.zhichibackend.module.shop.service;

import com.zhichi.zhichibackend.common.api.PageResult;
import com.zhichi.zhichibackend.common.constant.ShopLevels;
import com.zhichi.zhichibackend.common.exception.BizException;
import com.zhichi.zhichibackend.module.media.service.MediaUrlResolver;
import com.zhichi.zhichibackend.module.product.dto.ProductQuery;
import com.zhichi.zhichibackend.module.product.service.ProductQueryService;
import com.zhichi.zhichibackend.module.product.vo.ProductVO;
import com.zhichi.zhichibackend.module.shop.mapper.ShopMapper;
import com.zhichi.zhichibackend.module.shop.vo.ShopVO;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 店铺查询服务。
 */
@Service
public class ShopService {

    private static final int MAX_SHOP_TAGS = 4;

    private final ShopMapper shopMapper;
    private final ProductQueryService productService;
    private final MediaUrlResolver mediaUrlResolver;

    public ShopService(ShopMapper shopMapper, ProductQueryService productService,
                       MediaUrlResolver mediaUrlResolver) {
        this.shopMapper = shopMapper;
        this.productService = productService;
        this.mediaUrlResolver = mediaUrlResolver;
    }

    public List<ShopVO> list(String artisan) {
        List<ShopMapper.ShopRow> rows = shopMapper.selectList(blankToNull(artisan));
        return assemble(rows, false);
    }

    /** 按对外编号取店铺；纯数字时兼容内部主键 */
    public ShopVO detail(String sid) {
        ShopMapper.ShopRow row = findRow(sid);
        if (row == null) {
            throw BizException.notFound("店铺");
        }
        return assemble(List.of(row), true).get(0);
    }

    public PageResult<ProductVO> products(String sid, ProductQuery query) {
        ShopMapper.ShopRow row = findRow(sid);
        if (row == null) {
            throw BizException.notFound("店铺");
        }
        query.setShopId(String.valueOf(row.getId()));
        return productService.list(query);
    }

    private ShopMapper.ShopRow findRow(String sid) {
        String key = blankToNull(sid);
        if (key == null) {
            return null;
        }
        if (key.matches("\\d+")) {
            ShopMapper.ShopRow byId = shopMapper.selectById(Long.valueOf(key));
            if (byId != null) {
                return byId;
            }
        }
        return shopMapper.selectByNo(key);
    }

    private List<ShopVO> assemble(List<ShopMapper.ShopRow> rows, boolean detail) {
        if (rows == null || rows.isEmpty()) {
            return List.of();
        }
        List<Long> ids = rows.stream().map(ShopMapper.ShopRow::getId).toList();
        Map<Long, List<ShopMapper.MediaRow>> mediaMap = detail
                ? groupMedia(shopMapper.selectMedia(ids))
                : Map.of();

        List<ShopVO> result = new ArrayList<>(rows.size());
        for (ShopMapper.ShopRow row : rows) {
            result.add(toVO(row, mediaMap.getOrDefault(row.getId(), List.of())));
        }
        return result;
    }

    private Map<Long, List<ShopMapper.MediaRow>> groupMedia(List<ShopMapper.MediaRow> rows) {
        Map<Long, List<ShopMapper.MediaRow>> map = new HashMap<>();
        for (ShopMapper.MediaRow r : rows) {
            map.computeIfAbsent(r.getShopId(), k -> new ArrayList<>()).add(r);
        }
        return map;
    }

    private ShopVO toVO(ShopMapper.ShopRow row, List<ShopMapper.MediaRow> media) {
        ShopVO vo = new ShopVO();
        vo.setSid(row.getShopNo());
        vo.setId(row.getId());
        vo.setArtisan(nullToEmpty(row.getArtisanName()));
        vo.setShopName(nullToEmpty(row.getName()));
        vo.setAvatarText(vo.getArtisan().isEmpty() ? "匠" : vo.getArtisan().substring(0, 1));
        // 头像优先取店铺素材（shop_profile_media.avatar），没有时回落店主账号头像
        vo.setAvatarUrl(mediaUrlResolver.toUrl(row.getAvatarUrl()));
        vo.setLevel(row.getLevelCode());
        vo.setLevelText(ShopLevels.text(row.getLevelCode()));
        vo.setYears(row.getYearsInBusiness());
        vo.setCity(nullToEmpty(row.getCity()));
        vo.setRate(row.getGoodRate());
        vo.setRegion(nullToEmpty(row.getRegionCode()));
        vo.setRegionName(nullToEmpty(row.getRegionName()));
        vo.setHue(List.of(
                nullToEmpty(row.getHueFrom()),
                nullToEmpty(row.getHueTo())));
        vo.setIntro(nullToEmpty(row.getIntro()));
        vo.setTags(splitTags(row.getTagNames()));
        vo.setCoverUrl(mediaUrlResolver.toUrl(row.getCoverUrl()));
        vo.setFans(row.getFansCount() == null ? 0 : row.getFansCount());
        vo.setSince(row.getFoundedYear());
        vo.setCert(ShopLevels.cert(row.getLevelCode()));
        vo.setWorksCount(row.getWorksCount() == null ? 0 : row.getWorksCount());

        List<String> introImgs = new ArrayList<>();
        ShopVO.Video video = new ShopVO.Video();
        video.setUrl("");
        video.setTitle("");
        video.setDuration("");
        video.setPoster("");
        for (ShopMapper.MediaRow m : media) {
            String type = m.getMediaType() == null ? "" : m.getMediaType();
            if ("intro".equals(type)) {
                introImgs.add(mediaUrlResolver.toUrl(m.getObjectKey()));
            } else if ("avatar".equals(type)) {
                // 店铺素材里的头像优先于店主账号头像（店主可在店铺管理页单独设置）
                String avatar = mediaUrlResolver.toUrl(m.getObjectKey());
                if (!avatar.isEmpty()) {
                    vo.setAvatarUrl(avatar);
                }
            } else if ("cover".equals(type)) {
                String cover = mediaUrlResolver.toUrl(m.getObjectKey());
                if (!cover.isEmpty()) {
                    vo.setCoverUrl(cover);
                }
            } else if ("video".equals(type) && video.getUrl().isEmpty()) {
                video.setUrl(mediaUrlResolver.toUrl(m.getObjectKey()));
                video.setPoster(mediaUrlResolver.toUrl(m.getPosterKey()));
                video.setTitle(vo.getShopName());
                video.setDuration(formatDuration(m.getDurationSeconds()));
            }
        }
        vo.setIntroImgs(introImgs);
        vo.setVideo(video);
        return vo;
    }

    private List<String> splitTags(String joined) {
        if (joined == null || joined.isBlank()) {
            return List.of();
        }
        List<String> tags = Arrays.stream(joined.split(","))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .distinct()
                .toList();
        return tags.size() > MAX_SHOP_TAGS ? tags.subList(0, MAX_SHOP_TAGS) : tags;
    }

    private String formatDuration(Integer seconds) {
        if (seconds == null || seconds <= 0) {
            return "";
        }
        return String.format("%02d:%02d", seconds / 60, seconds % 60);
    }

    private static String nullToEmpty(String v) {
        return v == null ? "" : v;
    }

    private static String blankToNull(String v) {
        if (v == null) {
            return null;
        }
        String t = v.trim();
        return t.isEmpty() ? null : t;
    }
}
