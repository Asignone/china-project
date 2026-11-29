package com.zhichi.zhichibackend.module.shop.vo;

import lombok.Data;

import java.util.List;

/**
 * 店铺形象（{@code GET /shops/{sid}/profile}，P1）。
 *
 * <p><b>为什么每个素材同时给 key 与 url</b>：
 * <ul>
 *   <li>{@code url} 给前端直接渲染（历史外链原样、本地 key → {@code /api/v1/media/<key>}）；</li>
 *   <li>{@code key} 是写回时唯一被接受的输入（装修接口只收本地 key，避免把任意 URL 注入库）。</li>
 * </ul>
 * 若把两者合成一个字段，前端"读出来再存回去"时就会把解析后的绝对地址写进库，破坏"只存相对 key"的约束。
 *
 * <p><b>历史数据兼容</b>：老数据里 {@code object_key} 是完整 https 外链时，{@code key} 与 {@code url} 都是该外链，
 * 不做批量改写；写回时若该槽位未被修改，前端不会提交它，后端也不会覆盖。
 */
@Data
public class ShopProfileVO {

    private String sid;
    private Long shopId;
    private String shopName;
    private String intro;
    private String city;
    private Integer foundedYear;
    /** owner / staff / customer_service；公开读取时为 null */
    private String memberRole;

    private MediaRef avatar;
    private MediaRef cover;
    private VideoRef video;
    private List<MediaRef> introImgs;

    @Data
    public static class MediaRef {
        /** 写回时使用（本地相对 key 或历史外链） */
        private String key;
        /** 渲染使用 */
        private String url;

        public static MediaRef of(String key, String url) {
            MediaRef ref = new MediaRef();
            ref.setKey(key == null ? "" : key);
            ref.setUrl(url == null ? "" : url);
            return ref;
        }
    }

    @Data
    public static class VideoRef {
        private String key;
        private String url;
        private String posterKey;
        private String posterUrl;
        private Integer durationSeconds;
        /** {@code mm:ss}，与 C 端店铺详情的 video.duration 同口径 */
        private String duration = "";
    }
}
