package com.zhichi.zhichibackend.module.favorite.service;

import com.zhichi.zhichibackend.common.constant.ShopLevels;
import com.zhichi.zhichibackend.common.exception.BizException;
import com.zhichi.zhichibackend.common.exception.ErrorCode;
import com.zhichi.zhichibackend.module.favorite.dto.FavoriteAddRequest;
import com.zhichi.zhichibackend.module.favorite.mapper.FavoriteMapper;
import com.zhichi.zhichibackend.module.favorite.vo.FavoriteShopVO;
import com.zhichi.zhichibackend.module.favorite.vo.FavoriteWorkVO;
import com.zhichi.zhichibackend.module.product.service.ProductQueryService;
import com.zhichi.zhichibackend.module.product.vo.ProductVO;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;

/**
 * 收藏服务（作品 / 店铺）。
 *
 * <p><b>幂等</b>：收藏走 {@code INSERT IGNORE}（唯一键 {@code uk_user_target} 兜底），
 * 取消走无条件 {@code DELETE}。因此：
 * <ul>
 *   <li>重复收藏同一对象 → 始终 code=0，库里仍只有一行；</li>
 *   <li>重复取消 → 始终 code=0（本来就没有也算成功），前端"取消收藏"按钮不会因为
 *       另一端已经取消而报错。</li>
 * </ul>
 *
 * <p><b>归属</b>：{@code userId} 只来自已验签身份；不存在"按 userId 查别人收藏"的入口。
 *
 * <p><b>展示</b>：作品卡片字段复用 {@link ProductQueryService#listByIds} 的装配结果
 * （等级、渐变色、匠人、封面与作品列表同源），只额外补 {@code favAt}；
 * 已下架的作品仍会返回——收藏夹的语义是"我收藏过什么"，不是"现在能买什么"。
 */
@Service
public class FavoriteService {

    private static final Logger log = LoggerFactory.getLogger(FavoriteService.class);

    private static final String SHOP_STATUS_ACTIVE = "active";

    private final FavoriteMapper favoriteMapper;
    private final ProductQueryService productService;

    public FavoriteService(FavoriteMapper favoriteMapper, ProductQueryService productService) {
        this.favoriteMapper = favoriteMapper;
        this.productService = productService;
    }

    /* ============================================================
     * 读
     * ============================================================ */

    public List<FavoriteWorkVO> listWorks(long userId) {
        List<FavoriteMapper.FavoriteRow> rows = favoriteMapper.selectProductIds(userId);
        if (rows.isEmpty()) {
            return List.of();
        }

        List<Long> ids = new ArrayList<>(rows.size());
        Map<Long, Long> favAt = new HashMap<>();
        for (FavoriteMapper.FavoriteRow row : rows) {
            ids.add(row.getTargetId());
            favAt.put(row.getTargetId(), toEpochMilli(row.getCreatedAt()));
        }

        Map<Long, ProductVO> index = new HashMap<>();
        for (ProductVO vo : productService.listByIds(new ArrayList<>(new LinkedHashSet<>(ids)))) {
            index.put(vo.getId(), vo);
        }

        List<FavoriteWorkVO> result = new ArrayList<>(rows.size());
        for (Long id : new LinkedHashSet<>(ids)) {
            ProductVO product = index.get(id);
            if (product == null) {
                // 作品被硬删 / 属于测试店铺：收藏行按"已不可见"处理，不返回半截卡片。
                // 行本身保留（不清理），避免把用户的收藏悄悄删掉。
                continue;
            }
            result.add(toWorkVO(product, favAt.get(id)));
        }
        return result;
    }

    public List<FavoriteShopVO> listShops(long userId) {
        List<FavoriteMapper.ShopRow> rows = favoriteMapper.selectShops(userId);
        List<FavoriteShopVO> result = new ArrayList<>(rows.size());
        for (FavoriteMapper.ShopRow row : rows) {
            FavoriteShopVO vo = new FavoriteShopVO();
            vo.setSid(nullToEmpty(row.getShopNo()));
            vo.setId(row.getId());
            vo.setShopName(nullToEmpty(row.getName()));
            vo.setArtisan(nullToEmpty(row.getArtisanName()));
            vo.setLevel(nullToEmpty(row.getLevelCode()));
            vo.setLevelText(ShopLevels.text(row.getLevelCode()));
            vo.setCity(nullToEmpty(row.getCity()));
            vo.setFans(row.getFansCount() == null ? 0 : row.getFansCount());
            vo.setIntro(nullToEmpty(row.getIntro()));
            vo.setAvatarUrl(nullToEmpty(row.getAvatarUrl()));
            vo.setAvatarText(vo.getArtisan().isEmpty() ? "匠" : vo.getArtisan().substring(0, 1));
            vo.setHue(List.of(
                    nullToEmpty(row.getThemeColorFrom()),
                    nullToEmpty(row.getThemeColorTo())));
            vo.setFavAt(toEpochMilli(row.getCreatedAt()));
            result.add(vo);
        }
        return result;
    }

    public boolean hasProduct(long userId, String productId) {
        Long id = resolveProductId(productId);
        return id != null && favoriteMapper.exists(userId, FavoriteAddRequest.TYPE_PRODUCT, id) > 0;
    }

    public boolean hasShop(long userId, String sid) {
        Long id = resolveShopId(sid);
        return id != null && favoriteMapper.exists(userId, FavoriteAddRequest.TYPE_SHOP, id) > 0;
    }

    /* ============================================================
     * 写（幂等）
     * ============================================================ */

    public boolean add(long userId, FavoriteAddRequest request) {
        if (FavoriteAddRequest.TYPE_PRODUCT.equals(request.getTargetType())) {
            return addProduct(userId, request.getTargetId());
        }
        return addShop(userId, request.getTargetId());
    }

    private boolean addProduct(long userId, String rawId) {
        Long productId = resolveProductId(rawId);
        if (productId == null) {
            throw BizException.notFound("作品");
        }
        FavoriteMapper.ProductRef product = favoriteMapper.selectProduct(productId);
        if (product == null || product.getDeletedAt() != null || Boolean.TRUE.equals(product.getShopIsTest())) {
            throw BizException.notFound("作品");
        }
        if (!"on_sale".equalsIgnoreCase(product.getStatus())) {
            // 下架作品不允许**新增**收藏（列表里已收藏的仍可查看/取消）
            throw new BizException(ErrorCode.GONE, "作品已下架");
        }
        int affected = favoriteMapper.insertIgnore(userId, FavoriteAddRequest.TYPE_PRODUCT, productId);
        log.info("收藏作品 userId={} productId={} affected={}", userId, productId, affected);
        return true;   // 重复收藏也算成功（幂等）
    }

    private boolean addShop(long userId, String rawSid) {
        Long shopId = resolveShopId(rawSid);
        if (shopId == null) {
            throw BizException.notFound("店铺");
        }
        FavoriteMapper.ShopRef shop = favoriteMapper.selectShopById(shopId);
        if (shop == null || shop.getDeletedAt() != null || Boolean.TRUE.equals(shop.getIsTest())) {
            throw BizException.notFound("店铺");
        }
        if (!SHOP_STATUS_ACTIVE.equalsIgnoreCase(shop.getStatus())) {
            throw new BizException(ErrorCode.GONE, "店铺暂不可收藏");
        }
        int affected = favoriteMapper.insertIgnore(userId, FavoriteAddRequest.TYPE_SHOP, shopId);
        log.info("收藏店铺 userId={} shopId={} affected={}", userId, shopId, affected);
        return true;
    }

    public boolean removeProduct(long userId, String productId) {
        Long id = resolveProductId(productId);
        if (id != null) {
            favoriteMapper.delete(userId, FavoriteAddRequest.TYPE_PRODUCT, id);
        }
        return true;   // 幂等：不存在、id 非法都按"已取消"返回
    }

    public boolean removeShop(long userId, String sid) {
        Long id = resolveShopId(sid);
        if (id != null) {
            favoriteMapper.delete(userId, FavoriteAddRequest.TYPE_SHOP, id);
        }
        return true;
    }

    /* ============================================================
     * 内部
     * ============================================================ */

    /** 作品标识：数字按内部主键；否则按 product_no（P+数字）解析。解析不到返回 null。 */
    private Long resolveProductId(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String text = raw.trim();
        if (text.matches("\\d+")) {
            try {
                long id = Long.parseLong(text);
                return id > 0 ? id : null;
            } catch (NumberFormatException e) {
                return null;
            }
        }
        // 对外编号（如 P1001）在本模块不额外查一次：前端只用数字 id，
        // 多一种入口就多一条需要维护的解析路径，暂不支持。
        return null;
    }

    /** 店铺标识：数字先按内部主键，再按 shop_no；纯字母直接按 shop_no（如 S1）。 */
    private Long resolveShopId(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String text = raw.trim();
        if (text.matches("\\d+")) {
            try {
                FavoriteMapper.ShopRef byId = favoriteMapper.selectShopById(Long.parseLong(text));
                if (byId != null) {
                    return byId.getId();
                }
            } catch (NumberFormatException e) {
                return null;
            }
        }
        FavoriteMapper.ShopRef byNo = favoriteMapper.selectShopByNo(text);
        return byNo == null ? null : byNo.getId();
    }

    private FavoriteWorkVO toWorkVO(ProductVO product, Long favAt) {
        FavoriteWorkVO vo = new FavoriteWorkVO();
        vo.setId(product.getId());
        vo.setProductNo(nullToEmpty(product.getProductNo()));
        vo.setTitle(nullToEmpty(product.getTitle()));
        vo.setPrice(product.getPrice());
        vo.setOriginal(product.getOriginal());
        vo.setLevel(nullToEmpty(product.getLevel()));
        vo.setArtisan(product.getArtisan());
        vo.setHue(product.getHue() == null ? List.of() : product.getHue());
        vo.setCover(nullToEmpty(product.getCover()));
        vo.setShopId(nullToEmpty(product.getShopId()));
        vo.setFavAt(favAt);
        return vo;
    }

    private static long toEpochMilli(LocalDateTime time) {
        return time == null ? 0L : time.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli();
    }

    private static String nullToEmpty(String value) {
        return value == null ? "" : value;
    }
}
