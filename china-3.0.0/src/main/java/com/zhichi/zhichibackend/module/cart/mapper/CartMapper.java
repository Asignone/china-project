package com.zhichi.zhichibackend.module.cart.mapper;

import lombok.Data;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 购物车（{@code user_cart} + {@code user_cart_item}）。
 *
 * <p>一人一车：{@code user_cart.user_id} 上有唯一索引，本接口用
 * {@code INSERT IGNORE} 保证并发首次加购不会建出两个车。
 *
 * <p><b>归属</b>：所有对 {@code user_cart_item} 的写操作都以 {@code cart_id} 为条件，
 * 而 {@code cart_id} 只能由 {@link #selectCartIdByUser(long)} 按当前身份取到；
 * 行 id 与 cart_id 必须同时匹配，因此拿到别人的行 id 只会影响 0 行。
 */
@Mapper
public interface CartMapper {

    /** 我的车 id；没有车时返回 null（读路径不建车）。 */
    Long selectCartIdByUser(@Param("userId") long userId);

    /** 建车，已存在则忽略（唯一索引兜底）；返回受影响行数。 */
    int insertCart(@Param("userId") long userId);

    /** 车内所有行（含作品实时快照）。 */
    List<CartItemRow> selectItems(@Param("cartId") long cartId);

    /** 车内行 id 列表（整单覆盖时算差集用）。 */
    List<Long> selectItemIds(@Param("cartId") long cartId);

    /** 按行 id 取车内的行；不属于该车返回 null。 */
    CartItemRow selectItem(@Param("cartId") long cartId, @Param("itemId") long itemId);

    /** 按作品取车内行 id（同商品叠加数量用）。 */
    Long selectItemIdByProduct(@Param("cartId") long cartId, @Param("productId") long productId);

    int insertItem(@Param("cartId") long cartId,
                   @Param("productId") long productId,
                   @Param("quantity") int quantity,
                   @Param("selected") boolean selected);

    int updateItem(@Param("cartId") long cartId,
                   @Param("itemId") long itemId,
                   @Param("quantity") int quantity,
                   @Param("selected") boolean selected);

    int deleteItem(@Param("cartId") long cartId, @Param("itemId") long itemId);

    int deleteAllItems(@Param("cartId") long cartId);

    /** 保留给定行，删除其余（整单覆盖）。{@code keepIds} 为空时等价于清空。 */
    int deleteItemsNotIn(@Param("cartId") long cartId, @Param("keepIds") List<Long> keepIds);

    /** 加购 / 改数量前的作品校验：状态、库存模式、归属店铺是否测试数据。 */
    ProductRow selectProduct(@Param("productId") long productId);

    /** 车内行 + 作品实时展示字段（作品被硬删时字段为 null）。 */
    @Data
    class CartItemRow {
        private Long id;
        private Long productId;
        private Integer quantity;
        private Boolean selected;

        private String title;
        private BigDecimal price;
        private String themeColorFrom;
        private String themeColorTo;
        private String stockMode;
        private Integer inventory;
        private String productStatus;
        private LocalDateTime productDeletedAt;
        private String shopNo;
        private String levelCode;
        private String artisanName;
        private String coverKey;
    }

    /** 作品校验用最小读模型。 */
    @Data
    class ProductRow {
        private Long id;
        private String title;
        private BigDecimal price;
        private String status;
        private String stockMode;
        private Integer inventory;
        private LocalDateTime deletedAt;
        private String shopNo;
        private Boolean shopIsTest;
        private String levelCode;
        private String artisanName;
        private String themeColorFrom;
        private String themeColorTo;
        private String coverKey;
    }
}
