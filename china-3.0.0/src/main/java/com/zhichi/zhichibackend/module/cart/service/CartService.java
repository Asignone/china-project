package com.zhichi.zhichibackend.module.cart.service;

import com.zhichi.zhichibackend.common.exception.BizException;
import com.zhichi.zhichibackend.common.exception.ErrorCode;
import com.zhichi.zhichibackend.module.cart.dto.CartAddRequest;
import com.zhichi.zhichibackend.module.cart.dto.CartItemPatch;
import com.zhichi.zhichibackend.module.cart.dto.CartReplaceRequest;
import com.zhichi.zhichibackend.module.cart.mapper.CartMapper;
import com.zhichi.zhichibackend.module.cart.vo.CartVO;
import com.zhichi.zhichibackend.module.media.service.MediaUrlResolver;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * 购物车服务。
 *
 * <p><b>范围边界</b>：这里只做"暂存"。<b>不</b>预占库存、<b>不</b>生成订单、<b>不</b>改
 * {@code product.inventory} / {@code sales_count}。加购只校验"当前能否加"，
 * 真正的扣减发生在下单事务里（本阶段未实现，属于订单域）。
 *
 * <p><b>三处必须由服务端决定的数值</b>：
 * <ol>
 *   <li>价格：一律取 {@code product.price}，请求体里的 price 会被 DTO 拒绝；</li>
 *   <li>库存：现货取 {@code product.inventory}，定制不限；</li>
 *   <li>归属：{@code cart_id} 只由当前身份解析，行 id 必须同时属于该车。</li>
 * </ol>
 *
 * <p><b>事务</b>：写操作都包在一个事务里；整单覆盖（PUT）的"删除 + 更新 + 新增"
 * 要么全成功，要么全回滚，不会留下"删了几个、改了几个"的中间态。
 */
@Service
public class CartService {

    private static final Logger log = LoggerFactory.getLogger(CartService.class);

    private static final String STATUS_ON_SALE = "on_sale";
    private static final String STOCK_MODE_SPOT = "spot";

    private final CartMapper cartMapper;
    private final MediaUrlResolver urlResolver;

    public CartService(CartMapper cartMapper, MediaUrlResolver urlResolver) {
        this.cartMapper = cartMapper;
        this.urlResolver = urlResolver;
    }

    /* ============================================================
     * 读
     * ============================================================ */

    /** 我的车；没有车时返回空车（读路径不建车，避免 GET 产生写）。 */
    public CartVO get(long userId) {
        Long cartId = cartMapper.selectCartIdByUser(userId);
        if (cartId == null) {
            return emptyCart();
        }
        return assemble(cartMapper.selectItems(cartId));
    }

    /* ============================================================
     * 写
     * ============================================================ */

    @Transactional
    public CartVO addItem(long userId, CartAddRequest request) {
        CartMapper.ProductRow product = requireBuyable(request.getProductId());
        long cartId = ensureCart(userId);

        int add = request.getQuantity();
        Long existItemId = cartMapper.selectItemIdByProduct(cartId, product.getId());
        if (existItemId == null) {
            checkStock(product, add);
            cartMapper.insertItem(cartId, product.getId(), add, true);
            log.info("购物车新增 userId={} productId={} qty={}", userId, product.getId(), add);
        } else {
            CartMapper.CartItemRow exist = cartMapper.selectItem(cartId, existItemId);
            int merged = (exist == null ? 0 : exist.getQuantity()) + add;
            if (merged > CartAddRequest.MAX_QUANTITY) {
                throw BizException.invalidParam("单件作品最多 " + CartAddRequest.MAX_QUANTITY + " 件");
            }
            checkStock(product, merged);
            // 再次加购默认重新勾选：用户刚点"加入购物车"，意图就是要买它
            cartMapper.updateItem(cartId, existItemId, merged, true);
            log.info("购物车叠加 userId={} productId={} qty={}", userId, product.getId(), merged);
        }
        return get(userId);
    }

    @Transactional
    public CartVO patchItem(long userId, long itemId, CartItemPatch patch) {
        long cartId = requireCart(userId);
        CartMapper.CartItemRow item = cartMapper.selectItem(cartId, itemId);
        if (item == null) {
            throw BizException.notFound("购物车条目");
        }

        int quantity = patch.isQuantityPresent() ? patch.getQuantity() : item.getQuantity();
        boolean selected = patch.isSelectedPresent() ? patch.getSelected() : Boolean.TRUE.equals(item.getSelected());

        if (patch.isQuantityPresent()) {
            CartMapper.ProductRow product = requireBuyable(item.getProductId());
            checkStock(product, quantity);
        }
        cartMapper.updateItem(cartId, itemId, quantity, selected);
        return get(userId);
    }

    @Transactional
    public CartVO removeItem(long userId, long itemId) {
        long cartId = requireCart(userId);
        // 行必须属于我的车；不属于 → 404（不能返回 403，否则等于告诉对方"这个 id 存在"）
        if (cartMapper.selectItem(cartId, itemId) == null) {
            throw BizException.notFound("购物车条目");
        }
        cartMapper.deleteItem(cartId, itemId);
        return get(userId);
    }

    @Transactional
    public CartVO clear(long userId) {
        Long cartId = cartMapper.selectCartIdByUser(userId);
        if (cartId != null) {
            cartMapper.deleteAllItems(cartId);
        }
        return emptyCart();
    }

    /**
     * 整单覆盖。语义见 {@link CartReplaceRequest}：请求体即期望内容，未出现的行删除。
     *
     * <p>只在"带 product_id 且车内没有该作品"时新增，新增仍走
     * {@link #requireBuyable(long)} 与库存校验，不会因为走了批量接口就绕过校验。
     */
    @Transactional
    public CartVO replace(long userId, CartReplaceRequest request) {
        long cartId = ensureCart(userId);

        List<Long> ownedIds = cartMapper.selectItemIds(cartId);
        Set<Long> owned = new LinkedHashSet<>(ownedIds);
        List<Long> keep = new ArrayList<>();

        for (CartReplaceRequest.Item item : request.getItems()) {
            Long rowId = item.getRowId();
            if (rowId == null && item.getProductId() != null) {
                rowId = cartMapper.selectItemIdByProduct(cartId, item.getProductId());
            }

            if (rowId != null && owned.contains(rowId)) {
                CartMapper.CartItemRow exist = cartMapper.selectItem(cartId, rowId);
                int currentQuantity = exist == null || exist.getQuantity() == null ? 0 : exist.getQuantity();
                // 只改勾选（全选 / 取消全选）时不做商品校验：已下架的作品也必须能被取消勾选，
                // 否则"有一个失效作品就整单同步失败"，页面永远退不出全选态
                if (currentQuantity != item.getQuantity()) {
                    Long productId = exist == null ? item.getProductId() : exist.getProductId();
                    checkStock(requireBuyable(productId), item.getQuantity());
                }
                cartMapper.updateItem(cartId, rowId, item.getQuantity(), item.getSelected());
                keep.add(rowId);
                continue;
            }

            // 车内没有：只有给了 product_id 才新增；只给 id 的未知行静默跳过
            if (item.getProductId() != null) {
                CartMapper.ProductRow product = requireBuyable(item.getProductId());
                checkStock(product, item.getQuantity());
                cartMapper.insertItem(cartId, product.getId(), item.getQuantity(), item.getSelected());
            }
        }

        cartMapper.deleteItemsNotIn(cartId, keep);
        return get(userId);
    }

    /* ============================================================
     * 内部
     * ============================================================ */

    private long ensureCart(long userId) {
        Long cartId = cartMapper.selectCartIdByUser(userId);
        if (cartId != null) {
            return cartId;
        }
        // 唯一索引 + INSERT IGNORE：并发首购时只有一个能插入，另一个直接忽略
        cartMapper.insertCart(userId);
        Long created = cartMapper.selectCartIdByUser(userId);
        if (created == null) {
            throw new BizException(ErrorCode.INTERNAL_ERROR, "购物车初始化失败，请稍后重试");
        }
        return created;
    }

    private long requireCart(long userId) {
        Long cartId = cartMapper.selectCartIdByUser(userId);
        if (cartId == null) {
            throw BizException.notFound("购物车条目");
        }
        return cartId;
    }

    /**
     * 作品必须存在、未软删、在售、且不属于测试店铺（R19：测试数据不进真实链路）。
     *
     * <p>不存在与"测试数据"统一按 404 返回：不给调用方区分"没这个作品"与"这是测试作品"。
     */
    private CartMapper.ProductRow requireBuyable(Long productId) {
        if (productId == null) {
            throw BizException.notFound("作品");
        }
        CartMapper.ProductRow product = cartMapper.selectProduct(productId);
        if (product == null || product.getDeletedAt() != null || Boolean.TRUE.equals(product.getShopIsTest())) {
            throw BizException.notFound("作品");
        }
        if (!STATUS_ON_SALE.equalsIgnoreCase(product.getStatus())) {
            throw new BizException(ErrorCode.GONE, "作品已下架");
        }
        return product;
    }

    /** 现货受库存约束；定制（{@code custom}）不设上限，与商品页文案一致。 */
    private void checkStock(CartMapper.ProductRow product, int quantity) {
        if (!STOCK_MODE_SPOT.equalsIgnoreCase(product.getStockMode())) {
            return;
        }
        int inventory = product.getInventory() == null ? 0 : product.getInventory();
        if (inventory <= 0) {
            throw BizException.invalidParam("《" + safeTitle(product) + "》暂时缺货");
        }
        if (quantity > inventory) {
            throw BizException.invalidParam("《" + safeTitle(product) + "》库存不足，最多可购 " + inventory + " 件");
        }
    }

    private static String safeTitle(CartMapper.ProductRow product) {
        String title = product.getTitle();
        return title == null || title.isBlank() ? "该作品" : title;
    }

    private CartVO emptyCart() {
        CartVO vo = new CartVO();
        vo.setItems(List.of());
        vo.setTotalQuantity(0);
        vo.setTotalAmount(BigDecimal.ZERO);
        vo.setAllChecked(false);
        return vo;
    }

    private CartVO assemble(List<CartMapper.CartItemRow> rows) {
        List<CartVO.Item> items = new ArrayList<>(rows.size());
        int totalQuantity = 0;
        BigDecimal totalAmount = BigDecimal.ZERO;
        boolean allChecked = !rows.isEmpty();

        for (CartMapper.CartItemRow row : rows) {
            CartVO.Item item = new CartVO.Item();
            item.setId(row.getId());
            item.setProductId(row.getProductId());
            item.setShopId(nullToEmpty(row.getShopNo()));
            item.setTitle(nullToEmpty(row.getTitle()));
            item.setPrice(row.getPrice() == null ? BigDecimal.ZERO : row.getPrice());
            // 库里存 objectKey，前端要的是可渲染地址；不转换会让购物车缩略图 404
            item.setCover(urlResolver.toUrl(row.getCoverKey()));
            item.setHue(List.of(
                    nullToEmpty(row.getThemeColorFrom()),
                    nullToEmpty(row.getThemeColorTo())));
            item.setLevel(nullToEmpty(row.getLevelCode()));
            item.setArtisan(nullToEmpty(row.getArtisanName()));
            item.setCount(row.getQuantity() == null ? 0 : row.getQuantity());
            item.setChecked(Boolean.TRUE.equals(row.getSelected()));
            item.setStockMode(nullToEmpty(row.getStockMode()));
            item.setInventory(row.getInventory() == null ? 0 : row.getInventory());

            boolean available = isAvailable(row);
            item.setAvailable(available);

            if (item.getChecked()) {
                totalQuantity += item.getCount();
                if (available) {
                    totalAmount = totalAmount.add(item.getPrice().multiply(BigDecimal.valueOf(item.getCount())));
                }
            } else {
                allChecked = false;
            }
            items.add(item);
        }

        CartVO vo = new CartVO();
        vo.setItems(items);
        vo.setTotalQuantity(totalQuantity);
        vo.setTotalAmount(totalAmount);
        vo.setAllChecked(allChecked);
        return vo;
    }

    /** 行是否还能购买：作品在售、未软删、店铺未被硬删。库存不足不算"不可买"，在加购时拦截。 */
    private boolean isAvailable(CartMapper.CartItemRow row) {
        if (row.getProductId() == null || row.getTitle() == null) {
            return false;      // LEFT JOIN 未命中：作品被硬删
        }
        if (row.getProductDeletedAt() != null) {
            return false;
        }
        return STATUS_ON_SALE.equalsIgnoreCase(row.getProductStatus());
    }

    private static String nullToEmpty(String value) {
        return value == null ? "" : value;
    }
}
