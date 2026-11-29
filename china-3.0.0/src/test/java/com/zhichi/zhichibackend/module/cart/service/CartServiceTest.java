package com.zhichi.zhichibackend.module.cart.service;

import com.zhichi.zhichibackend.support.TestMediaResolver;

import com.zhichi.zhichibackend.common.exception.BizException;
import com.zhichi.zhichibackend.common.exception.ErrorCode;
import com.zhichi.zhichibackend.module.cart.dto.CartAddRequest;
import com.zhichi.zhichibackend.module.cart.dto.CartItemPatch;
import com.zhichi.zhichibackend.module.cart.dto.CartReplaceRequest;
import com.zhichi.zhichibackend.module.cart.mapper.CartMapper;
import com.zhichi.zhichibackend.module.cart.vo.CartVO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 购物车服务的业务规则（B 线）。
 *
 * <p>用内存版 {@link CartMapper} 复现"行 id 必须同时属于我的车"的 SQL 语义，
 * 重点验证四项：
 * <ol>
 *   <li>同商品加购是叠加，不新增行；</li>
 *   <li>现货受库存约束、定制不受限；</li>
 *   <li>他人行 id 改/删一律 404（且不影响他人数据）；</li>
 *   <li>整单覆盖 = 请求体即真实内容：未出现的行被删除。</li>
 * </ol>
 *
 * <p>本类不验证"下单扣库存"——本阶段根本没有下单，购物车也不会改
 * {@code product.inventory}（fake 里 inventory 是只读快照，改了会露馅）。
 */
class CartServiceTest {

    private static final long USER_A = 901L;
    private static final long USER_B = 902L;

    private FakeCartMapper mapper;
    private CartService service;

    @BeforeEach
    void setUp() {
        mapper = new FakeCartMapper();
        mapper.products.put(1001L, product(1001L, "天青釉柴烧主人杯", "368.00", "spot", 5, "on_sale"));
        mapper.products.put(1002L, product(1002L, "粉彩荷塘手绘盖碗", "520.00", "custom", 0, "on_sale"));
        mapper.products.put(1003L, product(1003L, "下架作品", "268.00", "spot", 5, "off_shelf"));
        service = new CartService(mapper, TestMediaResolver.create());
    }

    private static CartMapper.ProductRow product(long id, String title, String price,
                                                 String stockMode, int inventory, String status) {
        CartMapper.ProductRow row = new CartMapper.ProductRow();
        row.setId(id);
        row.setTitle(title);
        row.setPrice(new BigDecimal(price));
        row.setStockMode(stockMode);
        row.setInventory(inventory);
        row.setStatus(status);
        row.setShopNo("S1");
        row.setLevelCode("master");
        row.setArtisanName("章景泰");
        row.setShopIsTest(false);
        return row;
    }

    private static CartAddRequest add(long productId, int quantity) {
        Map<String, Object> body = new HashMap<>();
        body.put("product_id", productId);
        body.put("quantity", quantity);
        return CartAddRequest.from(body);
    }

    @Test
    @DisplayName("同商品再次加购是叠加数量，不新增行")
    void addMergesQuantity() {
        service.addItem(USER_A, add(1001, 2));
        CartVO cart = service.addItem(USER_A, add(1001, 1));

        assertThat(cart.getItems()).hasSize(1);
        assertThat(cart.getItems().get(0).getCount()).isEqualTo(3);
        assertThat(cart.getItems().get(0).getProductId()).isEqualTo(1001L);
        assertThat(cart.getTotalQuantity()).isEqualTo(3);
        assertThat(cart.getTotalAmount()).isEqualByComparingTo("1104.00");
    }

    @Test
    @DisplayName("现货超库存被拒绝；定制作品不受库存限制")
    void stockRules() {
        service.addItem(USER_A, add(1001, 4));
        assertThatThrownBy(() -> service.addItem(USER_A, add(1001, 2)))
                .isInstanceOf(BizException.class)
                .hasMessageContaining("库存不足");

        CartVO custom = service.addItem(USER_A, add(1002, 9));
        assertThat(custom.getItems()).anySatisfy(i -> {
            assertThat(i.getProductId()).isEqualTo(1002L);
            assertThat(i.getCount()).isEqualTo(9);
        });
    }

    @Test
    @DisplayName("不存在 / 已下架作品：404 与 410 分开报")
    void unavailableProducts() {
        assertThatThrownBy(() -> service.addItem(USER_A, add(999999, 1)))
                .isInstanceOf(BizException.class)
                .extracting(e -> ((BizException) e).getErrorCode())
                .isEqualTo(ErrorCode.NOT_FOUND);

        assertThatThrownBy(() -> service.addItem(USER_A, add(1003, 1)))
                .isInstanceOf(BizException.class)
                .extracting(e -> ((BizException) e).getErrorCode())
                .isEqualTo(ErrorCode.GONE);
    }

    @Test
    @DisplayName("他人的行 id：改 / 删都是 404，且本人车与数据不受影响")
    void foreignItemIsNotReachable() {
        CartVO mine = service.addItem(USER_A, add(1001, 2));
        long itemId = mine.getItems().get(0).getId();

        Map<String, Object> patchBody = new HashMap<>();
        patchBody.put("quantity", 1);
        CartItemPatch patch = CartItemPatch.from(patchBody);

        assertThatThrownBy(() -> service.patchItem(USER_B, itemId, patch))
                .isInstanceOf(BizException.class)
                .extracting(e -> ((BizException) e).getErrorCode())
                .isEqualTo(ErrorCode.NOT_FOUND);
        assertThatThrownBy(() -> service.removeItem(USER_B, itemId))
                .isInstanceOf(BizException.class)
                .extracting(e -> ((BizException) e).getErrorCode())
                .isEqualTo(ErrorCode.NOT_FOUND);

        assertThat(service.get(USER_B).getItems()).isEmpty();
        assertThat(service.get(USER_A).getItems()).hasSize(1);
        assertThat(service.get(USER_A).getItems().get(0).getCount()).isEqualTo(2);
    }

    @Test
    @DisplayName("整单覆盖：请求体里没有的行被删除，出现过的行按新值更新")
    void replaceDeletesMissingRows() {
        service.addItem(USER_A, add(1001, 2));
        CartVO cart = service.addItem(USER_A, add(1002, 1));
        long keepId = cart.getItems().stream()
                .filter(i -> i.getProductId() == 1002L).findFirst().orElseThrow().getId();

        Map<String, Object> row = new HashMap<>();
        row.put("id", keepId);
        row.put("quantity", 3);
        row.put("selected", false);
        Map<String, Object> body = new HashMap<>();
        body.put("items", List.of(row));

        CartVO after = service.replace(USER_A, CartReplaceRequest.from(body));
        assertThat(after.getItems()).hasSize(1);
        assertThat(after.getItems().get(0).getId()).isEqualTo(keepId);
        assertThat(after.getItems().get(0).getCount()).isEqualTo(3);
        assertThat(after.getItems().get(0).getChecked()).isFalse();
        assertThat(after.getTotalAmount()).isEqualByComparingTo("0");
    }

    @Test
    @DisplayName("整单覆盖里的他人行 id 被静默跳过，不会改到别人的车")
    void replaceIgnoresForeignRows() {
        CartVO bCart = service.addItem(USER_B, add(1001, 2));
        long bItemId = bCart.getItems().get(0).getId();

        Map<String, Object> row = new HashMap<>();
        row.put("id", bItemId);
        row.put("quantity", 5);
        row.put("selected", true);
        Map<String, Object> body = new HashMap<>();
        body.put("items", List.of(row));

        CartVO aCart = service.replace(USER_A, CartReplaceRequest.from(body));
        assertThat(aCart.getItems()).isEmpty();
        assertThat(service.get(USER_B).getItems().get(0).getCount()).isEqualTo(2);
    }

    @Test
    @DisplayName("勾选合计只算勾选行，取消勾选后金额归零")
    void totalOnlyCountsChecked() {
        CartVO cart = service.addItem(USER_A, add(1001, 2));
        long itemId = cart.getItems().get(0).getId();

        Map<String, Object> patchBody = new HashMap<>();
        patchBody.put("selected", false);
        CartVO after = service.patchItem(USER_A, itemId, CartItemPatch.from(patchBody));

        assertThat(after.getItems().get(0).getChecked()).isFalse();
        assertThat(after.getAllChecked()).isFalse();
        assertThat(after.getTotalAmount()).isEqualByComparingTo("0");
        assertThat(after.getTotalQuantity()).isZero();
    }

    @Test
    @DisplayName("清空只删行，不删车、不动商品库存")
    void clearKeepsCartAndProduct() {
        service.addItem(USER_A, add(1001, 2));
        CartVO after = service.clear(USER_A);

        assertThat(after.getItems()).isEmpty();
        assertThat(mapper.cartIdOf(USER_A)).isNotNull();
        assertThat(mapper.products.get(1001L).getInventory()).isEqualTo(5);
    }

    /* ============================================================
     * 内存版 Mapper
     * ============================================================ */
    static final class FakeCartMapper implements CartMapper {

        final Map<Long, ProductRow> products = new HashMap<>();
        private final Map<Long, Long> cartByUser = new HashMap<>();
        private final Map<Long, Map<Long, Row>> itemsByCart = new HashMap<>();
        private final AtomicLong cartSeq = new AtomicLong(1);
        private final AtomicLong itemSeq = new AtomicLong(1);

        long cartIdOf(long userId) {
            Long id = cartByUser.get(userId);
            return id == null ? 0L : id;
        }

        @Override
        public Long selectCartIdByUser(long userId) {
            return cartByUser.get(userId);
        }

        @Override
        public int insertCart(long userId) {
            if (cartByUser.containsKey(userId)) {
                return 0;
            }
            long id = cartSeq.getAndIncrement();
            cartByUser.put(userId, id);
            itemsByCart.put(id, new LinkedHashMap<>());
            return 1;
        }

        @Override
        public List<CartItemRow> selectItems(long cartId) {
            List<CartItemRow> list = new ArrayList<>();
            for (Row row : itemsByCart.getOrDefault(cartId, Map.of()).values()) {
                list.add(toItemRow(row));
            }
            return list;
        }

        @Override
        public List<Long> selectItemIds(long cartId) {
            return new ArrayList<>(itemsByCart.getOrDefault(cartId, Map.of()).keySet());
        }

        @Override
        public CartItemRow selectItem(long cartId, long itemId) {
            Row row = itemsByCart.getOrDefault(cartId, Map.of()).get(itemId);
            return row == null ? null : toItemRow(row);
        }

        @Override
        public Long selectItemIdByProduct(long cartId, long productId) {
            for (Row row : itemsByCart.getOrDefault(cartId, Map.of()).values()) {
                if (row.productId == productId) {
                    return row.id;
                }
            }
            return null;
        }

        @Override
        public int insertItem(long cartId, long productId, int quantity, boolean selected) {
            Map<Long, Row> items = itemsByCart.computeIfAbsent(cartId, k -> new LinkedHashMap<>());
            long id = itemSeq.getAndIncrement();
            items.put(id, new Row(id, productId, quantity, selected));
            return 1;
        }

        @Override
        public int updateItem(long cartId, long itemId, int quantity, boolean selected) {
            Row row = itemsByCart.getOrDefault(cartId, Map.of()).get(itemId);
            if (row == null) {
                return 0;
            }
            row.quantity = quantity;
            row.selected = selected;
            return 1;
        }

        @Override
        public int deleteItem(long cartId, long itemId) {
            Map<Long, Row> items = itemsByCart.getOrDefault(cartId, Map.of());
            return items.remove(itemId) == null ? 0 : 1;
        }

        @Override
        public int deleteAllItems(long cartId) {
            Map<Long, Row> items = itemsByCart.get(cartId);
            if (items == null) {
                return 0;
            }
            int n = items.size();
            items.clear();
            return n;
        }

        @Override
        public int deleteItemsNotIn(long cartId, List<Long> keepIds) {
            Map<Long, Row> items = itemsByCart.get(cartId);
            if (items == null) {
                return 0;
            }
            List<Long> toRemove = new ArrayList<>();
            for (Long id : items.keySet()) {
                if (keepIds == null || !keepIds.contains(id)) {
                    toRemove.add(id);
                }
            }
            toRemove.forEach(items::remove);
            return toRemove.size();
        }

        @Override
        public ProductRow selectProduct(long productId) {
            return products.get(productId);
        }

        private CartItemRow toItemRow(Row row) {
            ProductRow p = products.get(row.productId);
            CartItemRow out = new CartItemRow();
            out.setId(row.id);
            out.setProductId(row.productId);
            out.setQuantity(row.quantity);
            out.setSelected(row.selected);
            if (p != null) {
                out.setTitle(p.getTitle());
                out.setPrice(p.getPrice());
                out.setStockMode(p.getStockMode());
                out.setInventory(p.getInventory());
                out.setProductStatus(p.getStatus());
                out.setProductDeletedAt(p.getDeletedAt());
                out.setShopNo(p.getShopNo());
                out.setLevelCode(p.getLevelCode());
                out.setArtisanName(p.getArtisanName());
                out.setCoverKey(p.getCoverKey());
                out.setThemeColorFrom(p.getThemeColorFrom());
                out.setThemeColorTo(p.getThemeColorTo());
            }
            return out;
        }

        static final class Row {
            final long id;
            final long productId;
            int quantity;
            boolean selected;

            Row(long id, long productId, int quantity, boolean selected) {
                this.id = id;
                this.productId = productId;
                this.quantity = quantity;
                this.selected = selected;
            }
        }
    }
}
