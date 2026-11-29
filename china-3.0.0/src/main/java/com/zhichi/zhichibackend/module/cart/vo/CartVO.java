package com.zhichi.zhichibackend.module.cart.vo;

import lombok.Data;

import java.math.BigDecimal;
import java.util.List;

/**
 * 购物车视图：{@code {items, totalQuantity, totalAmount, allChecked}}。
 *
 * <p>与小程序 {@code repositories/cart.repository.js#normalize} 的字段一一对应：
 * {@code id / shopId / title / price / cover / hue / level / artisan / count / checked}。
 * 额外给出 {@code productId}——行 id（{@code id}）是购物车行主键，不能拿去打开作品详情页，
 * 页面跳转与"相似推荐"必须用作品 id。
 *
 * <p>{@code totalAmount} 只把**勾选且可购买**的行计入（服务端按 product.price 现算），
 * 仅用于展示；下单金额由订单域重新计算（本阶段不实现下单）。
 */
@Data
public class CartVO {

    private List<Item> items;
    private Integer totalQuantity;
    private BigDecimal totalAmount;
    private Boolean allChecked;

    @Data
    public static class Item {
        /** 购物车行 id：PATCH / DELETE /cart/items/{id} 用它 */
        private Long id;
        /** 作品 id：详情页跳转、相似推荐用它 */
        private Long productId;
        /** 店铺对外编号 shop_no */
        private String shopId;
        private String title;
        /** 实时价格（product.price），不是加购时的快照 */
        private BigDecimal price;
        private String cover;
        private List<String> hue;
        /** 匠人等级 code：cert / premium / master */
        private String level;
        /** 匠人姓名（拍平，页面直接展示） */
        private String artisan;
        private Integer count;
        private Boolean checked;
        /** spot 现货 / custom 定制 */
        private String stockMode;
        private Integer inventory;
        /** 是否还能购买（下架 / 软删 / 超库存 → false）；不影响列表展示，只影响结算资格 */
        private Boolean available;
    }
}
