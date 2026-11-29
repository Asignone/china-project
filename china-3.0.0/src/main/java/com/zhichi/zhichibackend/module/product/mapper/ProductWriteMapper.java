package com.zhichi.zhichibackend.module.product.mapper;

import lombok.Data;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 作品（商品）管理写模型（P2）。
 *
 * <p>与 {@link ProductQueryMapper} 的分工：本 Mapper 只服务匠人端管理（草稿 / 待审 / 下架 / 在售全状态可见），
 * C 端读模型仍走 {@code ProductQueryMapper}，两条链路的可见性口径不共享，避免"管理端加个状态过滤把 C 端带崩"。
 *
 * <p>所有 SQL 在 {@code resources/mapper/ProductWriteMapper.xml}；动态条件不进注解。
 */
@Mapper
public interface ProductWriteMapper {

    /* ============================================================
     * 读（管理端）
     * ============================================================ */

    List<ManageRow> selectManagePage(@Param("shopId") long shopId,
                                     @Param("status") String status,
                                     @Param("keyword") String keyword,
                                     @Param("offset") int offset,
                                     @Param("limit") int limit);

    long countManage(@Param("shopId") long shopId,
                     @Param("status") String status,
                     @Param("keyword") String keyword);

    /**
     * 管理端详情：不看 status、不排除测试店（店主必须能编辑自己的测试店作品）。
     * 软删作品视为不存在。店铺信息一并带出，避免二次查询。
     */
    ManageRow selectManageDetail(@Param("id") long id);

    /** 作品 → 店铺（含软删判定）；供归属校验与状态流转复用。 */
    Long selectShopId(@Param("id") long id);

    /** 店铺对外编号 → 内部主键（管理列表按 sid 路由，服务层再校验成员归属）。 */
    Long selectShopIdByNo(@Param("shopNo") String shopNo);

    /** 带行锁的读取，用于状态流转（并发双击不会同时通过）。仅取流转需要的列。 */
    StatusRow selectForUpdate(@Param("id") long id);

    /* ============================================================
     * 读（平台审核端，P3）
     *
     * 与商家端读的两处差别：**跨店铺**（不按 shop_id 收口）、可按店铺筛。
     * 复用同一份 manageColumns，保证"审核员看到的"与"商家看到的"字段口径一致。
     * ============================================================ */

    List<ManageRow> selectAuditPage(@Param("status") String status,
                                    @Param("keyword") String keyword,
                                    @Param("shopId") Long shopId,
                                    @Param("offset") int offset,
                                    @Param("limit") int limit);

    long countAudit(@Param("status") String status,
                    @Param("keyword") String keyword,
                    @Param("shopId") Long shopId);

    /** 审核历史（按时间倒序，最多 50 条）：驳回原因与流转轨迹的唯一来源。 */
    List<StatusLogRow> selectStatusLogs(@Param("productId") long productId);

    /* ============================================================
     * 写（product 主表）
     * ============================================================ */

    int insertProduct(ProductInsert row);

    int updateProductNo(@Param("id") long id, @Param("productNo") String productNo);

    int updateBasic(@Param("u") ProductUpdate update);

    int updateStatus(@Param("id") long id,
                     @Param("status") String status,
                     @Param("publishedAt") LocalDateTime publishedAt,
                     @Param("fillPublished") boolean fillPublished);

    /**
     * 平台审核专用：带<b>源状态谓词</b>的状态迁移。
     *
     * <p>{@code AND status = #{from}} 是并发审核的最后一道闸：即使两个管理员同时点"通过"，
     * 第二个 UPDATE 也只影响 0 行，调用方据此返回 409，而不是把已通过的再"通过"一次。
     * 与 {@code selectForUpdate} 行锁配合构成双保险（行锁防等待期内读到旧值，谓词防漏判）。
     */
    int updateStatusFrom(@Param("id") long id,
                         @Param("from") String from,
                         @Param("to") String to,
                         @Param("publishedAt") LocalDateTime publishedAt,
                         @Param("fillPublished") boolean fillPublished);

    int softDelete(@Param("id") long id);

    /* ============================================================
     * 写（关联表：媒体 / 属性 / 器形 / 标签 / 流水）
     * ============================================================ */

    List<MediaRow> selectMedia(@Param("productId") long productId);

    int deleteMediaByRoles(@Param("productId") long productId, @Param("roles") List<String> roles);

    int insertMedia(MediaInsert row);

    List<AttrRow> selectAttributes(@Param("productId") long productId);

    int deleteAttributes(@Param("productId") long productId);

    int insertAttribute(AttrInsert row);

    List<VesselRow> selectVessels(@Param("productId") long productId);

    int deleteVessels(@Param("productId") long productId);

    int insertVessel(@Param("productId") long productId, @Param("categoryId") long categoryId);

    List<TagRow> selectTags(@Param("productId") long productId);

    int deleteTags(@Param("productId") long productId);

    int insertTag(@Param("productId") long productId, @Param("tagId") long tagId);

    int insertStatusLog(StatusLog row);

    /* ============================================================
     * 字典解析（code / name → catalog_category.id、标签 id）
     * ============================================================ */

    Long selectCategoryIdByCode(@Param("type") String categoryType, @Param("code") String code);

    Long selectCategoryIdByName(@Param("type") String categoryType, @Param("name") String name);

    Long selectCraftSubId(@Param("craftCode") String craftCode, @Param("name") String name);

    Long selectTagIdByName(@Param("name") String name);

    /* ============================================================
     * 行对象
     * ============================================================ */

    @Data
    class ManageRow {
        private Long id;
        private String productNo;
        private Long shopId;
        private String shopNo;
        private String shopName;
        private String title;
        private String description;
        private BigDecimal price;
        private BigDecimal originalPrice;
        private String themeColorFrom;
        private String themeColorTo;
        private String stockMode;
        private Integer inventory;
        private Integer salesCount;
        private String status;
        private String sizeNote;
        private LocalDateTime publishedAt;
        private LocalDateTime createdAt;
        private LocalDateTime updatedAt;

        private String sceneCode;
        private String sceneName;
        private String craftCode;
        private String craftName;
        private String craftSubName;
        private String regionCode;
        private String regionName;

        /**
         * 最近一次驳回原因（来自 {@code product_review_status_log.note}，to_status='rejected' 的最新一条）。
         *
         * <p>P2 阶段该字段恒为空串（没有审核动作）；P3 起由审核驳回写入。
         * 不新增 {@code product.reject_reason} 列：驳回原因是审核流水的一个事件属性，
         * 存在流水表里天然保留"被驳回几次、每次原因是什么"的历史。
         */
        private String rejectReason;

        /** 最近一次提交审核的时间（to_status='pending' 的最新一条流水）；从未提审为 null。 */
        private LocalDateTime submittedAt;
    }

    /** 状态流转所需的只读快照（SELECT ... FOR UPDATE）。 */
    @Data
    class StatusRow {
        private Long id;
        private Long shopId;
        private String status;
        private LocalDateTime publishedAt;
        /** 对外编号：审计 target_id 优先用业务编号而不是内部主键（P3 审核审计） */
        private String productNo;
    }

    @Data
    class ProductInsert {
        /** 自增主键回填（useGeneratedKeys） */
        private Long id;
        private String productNo;
        private Long shopId;
        private String title;
        private String description;
        private Long sceneId;
        private Long craftId;
        private Long craftSubId;
        private Long regionId;
        private BigDecimal price;
        private BigDecimal originalPrice;
        private String themeColorFrom;
        private String themeColorTo;
        private String stockMode;
        private Integer inventory;
        private String status;
        private String sizeNote;
    }

    /**
     * 部分更新载体。
     *
     * <p><b>null 与 provided 的区别</b>：{@code craftSubId} / {@code regionId} / {@code originalPrice}
     * 本身允许为 null（库里就是 NULL），所以不能只靠 "字段是否为 null" 判断要不要更新——
     * 否则"清空划线价"会被当成"不改"。由 {@code *Provided} 标记表达"这次请求显式指定了该字段"。
     */
    @Data
    class ProductUpdate {
        private Long id;
        private String title;
        private String description;
        private Long sceneId;
        private Long craftId;
        private Long craftSubId;
        private boolean craftSubProvided;
        private Long regionId;
        private boolean regionProvided;
        private BigDecimal price;
        private BigDecimal originalPrice;
        private boolean originalPriceProvided;
        private String themeColorFrom;
        private String themeColorTo;
        private String stockMode;
        private Integer inventory;
        private String sizeNote;
    }

    @Data
    class MediaRow {
        private Long id;
        private String mediaRole;
        private String objectKey;
        private String posterKey;
        private Integer durationSeconds;
        private Integer sortNo;
    }

    @Data
    class MediaInsert {
        private Long productId;
        /** image / video，由服务层按 mediaRole 归一，SQL 不猜字符串 */
        private String mediaType;
        private String mediaRole;
        private String objectKey;
        private String posterKey;
        private Integer durationSeconds;
        private Integer sortNo;
    }

    @Data
    class AttrRow {
        private String attributeGroup;
        private String attributeName;
        private String attributeValue;
        private Integer sortNo;
    }

    @Data
    class AttrInsert {
        private Long productId;
        private String attributeGroup;
        private String attributeName;
        private String attributeValue;
        private Integer sortNo;
    }

    @Data
    class VesselRow {
        private String name;
    }

    @Data
    class TagRow {
        private String name;
    }

    @Data
    class StatusLog {
        private Long productId;
        private Long actorUserId;
        private String fromStatus;
        private String toStatus;
        private String note;
    }

    /** 审核流水行（读模型）。 */
    @Data
    class StatusLogRow {
        private Long id;
        private Long actorUserId;
        private String fromStatus;
        private String toStatus;
        private String note;
        private LocalDateTime createdAt;
    }
}
