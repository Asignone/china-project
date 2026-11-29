package com.zhichi.zhichibackend.module.product.vo;

import lombok.Data;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

/**
 * 管理端作品视图（P2）。
 *
 * <p><b>与 C 端 {@code ProductVO} 的差别</b>：管理端要看到草稿/待审/下架/驳回全状态，
 * 且媒体要同时给出「渲染地址」与「写回 key」两套字段——前端 {@code pages/publish} 编辑回填
 * 依赖成对的 {@code cover + coverKey}、{@code gallery + galleryKeys}、{@code introImgs + introKeys}、
 * {@code video + videoKey}（url 用于展示，key 用于写回），避免"展示的是外链、写回却拿不到 key"。
 *
 * <p>字段名严格对齐小程序 {@code services/productAdmin.service.js} 的 {@code decorate()} 与
 * {@code pages/publish/publish.js} 的 {@code loadDetail()}：
 * <ul>
 *   <li>列表消费：{@code id / productNo / title / price / status / stockMode / inventory / salesCount /
 *       updatedAt / rejectReason / cover / hue}；{@code statusText / priceText / actions / editable} 由前端算；</li>
 *   <li>详情消费：另加 {@code description / originalPrice / sizeNote / scene / craft / craftSub / region /
 *       coverKey / gallery / galleryKeys / introImgs / introKeys / video / videoKey / material}。</li>
 * </ul>
 */
@Data
public class ProductManageVO {

    private Long id;
    private String productNo;
    private Long shopId;
    /** 店铺对外编号（shop_no） */
    private String sid;
    private String shopName;

    private String title;
    /** 作品描述；与 C 端 ProductVO 的 desc 同语义，这里统一叫 description（前端 buildPayload 也用它） */
    private String description;
    private BigDecimal price;
    private BigDecimal originalPrice;

    private String scene;
    private String sceneName;
    private String craft;
    private String craftName;
    private String craftSub;
    private String region;
    private String regionName;

    /** spot 现货 / custom 定制 */
    private String stockMode;
    private Integer inventory;
    private Integer salesCount;
    private String sizeNote;

    /** draft / pending / on_sale / off_shelf / rejected */
    private String status;
    private String statusText;

    /** 驳回原因（取自 product_review_status_log.note 最新一条 rejected；未驳回过为空串） */
    private String rejectReason;

    /** 最近一次提交审核时间（yyyy-MM-dd HH:mm）；从未提审为 null */
    private String submittedAt;

    /**
     * 审核流转历史（仅平台审核详情接口 {@code GET /admin/products/{id}} 填充，商家端为 null）。
     *
     * <p>管理员需要看到"这件作品被谁在什么时候从什么状态改成什么状态、附了什么意见"，
     * 这是判断"是否重复送审、上次为什么被驳回"的依据。
     */
    private List<AuditLog> auditLogs;

    /** 卡片渐变色 [起, 止]，列表无图/加载中的兜底底色 */
    private List<String> hue;

    /* ---------- 媒体：url 用于渲染，key 用于写回（成对返回） ---------- */

    private String cover;           // 封面渲染地址
    private String coverKey;        // 封面写回 key
    private List<String> gallery;   // 画廊渲染地址
    private List<String> galleryKeys;
    private List<String> introImgs; // 介绍图渲染地址
    private List<String> introKeys;
    private Video video;
    private String videoKey;        // 视频写回 key（video.key 同义，双字段保证前端两种取法都对）

    /* ---------- 属性 ---------- */

    private List<String> vessels;
    private List<String> tags;
    private Map<String, String> spec;
    private Material material;

    /** yyyy-MM-dd HH:mm */
    private String publishedAt;
    private String createdAt;
    private String updatedAt;

    @Data
    public static class Video {
        private String key;
        private String url;
        private String posterKey;
        private String posterUrl;
        private Integer durationSeconds;
        /** 展示用 mm:ss */
        private String duration;

        public static Video empty() {
            Video v = new Video();
            v.setKey("");
            v.setUrl("");
            v.setPosterKey("");
            v.setPosterUrl("");
            v.setDurationSeconds(0);
            v.setDuration("");
            return v;
        }
    }

    @Data
    public static class Material {
        private String body;
        private String firing;
        private String surface;
        private String pigment;
    }

    /** 一条审核流水。 */
    @Data
    public static class AuditLog {
        /** 操作人账号 id（管理员）；商家自己提审时也是该商家 id，前端按 fromStatus 区分 */
        private String actorUserId;
        private String fromStatus;
        private String toStatus;
        /** 流转文案：提交平台审核 / 审核通过 / 审核驳回 / 商家下架 … */
        private String note;
        /** yyyy-MM-dd HH:mm */
        private String createdAt;
    }
}
