package com.zhichi.zhichibackend.module.history.vo;

import lombok.Getter;
import lombok.Setter;

/**
 * 浏览足迹条目（{@code GET /api/v1/history} 的返回元素）。
 *
 * <p><b>为什么同时返回 {@code id} 与 {@code productId}</b>：
 * {@code DELETE /history/{id}} 删的是<b>足迹行</b>（按 {@code user_browse_history.id} 归属校验），
 * 而跳转作品详情必须用 <b>作品 id</b>。早前前端把两者当成同一个值，
 * 结果"删除"删错行、"进入详情"传错 id。这里两个字段都给，语义各自唯一，前端不再猜。
 *
 * <p><b>字段口径</b>：
 * <ul>
 *   <li>{@code id} / {@code productId} 用字符串——小程序网络层不保证 long 不丢精度；</li>
 *   <li>{@code at} 是毫秒时间戳，供前端按"今天 / 昨天 / 更早"分组直接比较；</li>
 *   <li>{@code viewedAt} 同时给出可读时间，便于排查而不必反算；</li>
 *   <li>{@code hueFrom} / {@code hueTo} 取自作品主题色，前端不必再自己配色。</li>
 * </ul>
 */
@Getter
@Setter
public class HistoryVO {

    /** 足迹行 id（删除用）。 */
    private String id;
    /** 作品 id（跳详情用）。 */
    private String productId;
    private String title;
    private String price;
    private String cover;
    private String hueFrom;
    private String hueTo;
    /** 店铺名（前端展示为"匠人/店铺"）。 */
    private String artisan;
    /** 浏览时间毫秒时间戳。 */
    private long at;
    private String viewedAt;
}
