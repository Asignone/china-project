package com.zhichi.zhichibackend.module.favorite.vo;

import com.zhichi.zhichibackend.module.product.vo.ProductVO;
import lombok.Data;

import java.math.BigDecimal;
import java.util.List;

/**
 * 收藏的作品（扁平形状，直接喂给 {@code components/product-card}）。
 *
 * <p>为什么不直接返回 {@link ProductVO}：列表要额外带 {@code favAt}（前端按收藏时间倒序），
 * 而 {@code ProductVO} 属于公开作品契约，塞进"用户私有时间戳"会让同一份 VO 出现
 * "有时有、有时没有"的字段。这里只保留卡片真正消费的字段，并复用
 * {@link ProductVO.Artisan} 保证匠人三项的语义与作品列表完全一致。
 *
 * <p>{@code favAt} 是 epoch 毫秒（数字）：前端用 {@code b.favAt - a.favAt} 排序，
 * 字符串日期相减会得到 {@code NaN}。
 */
@Data
public class FavoriteWorkVO {

    /** 作品 id（取消收藏、跳详情页都用它） */
    private Long id;
    private String productNo;
    private String title;
    private BigDecimal price;
    private BigDecimal original;
    /** cert / premium / master */
    private String level;
    private ProductVO.Artisan artisan;
    /** 卡片渐变底色 [起, 止] */
    private List<String> hue;
    private String cover;
    /** 店铺对外编号 shop_no */
    private String shopId;
    /** 收藏时间（epoch 毫秒） */
    private Long favAt;
}
