package com.zhichi.zhichibackend.module.admin.mapper;

import lombok.Data;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 平台后台 · 店铺审核与资质审核数据访问（P3 · 店铺与匠人审核）。
 *
 * <p>与 {@code ShopMapper} / {@code ShopMemberMapper} 的分工：
 * <ul>
 *   <li>{@code ShopMapper}：C 端店铺读模型（形象、作品聚合、粉丝数）；</li>
 *   <li>{@code ShopMemberMapper}：归属判定（"这家店是不是你的"）；</li>
 *   <li><b>本接口</b>：平台视角（跨店铺队列、全状态、含测试店、资质文件、审核流水），
 *       只服务 {@code /admin/**}，不参与任何 C 端查询。</li>
 * </ul>
 *
 * <p><b>为什么不复用 C 端 SQL</b>：C 端一律过滤 {@code is_test=0} 且只认 {@code status='active'}；
 * 管理端必须能看见测试店、暂停店和待审店，两套口径混用会互相污染。
 */
@Mapper
public interface AdminShopAuditMapper {

    /** 店铺总数（管理端视角，含测试店）。 */
    long countShops(@Param("status") String status,
                    @Param("keyword") String keyword,
                    @Param("isTest") Boolean isTest);

    /** 店铺分页（管理端视角）：店主账号 + 作品数 + 待审资质数一并带回，避免列表页 N+1。 */
    List<ShopAdminRow> selectShops(@Param("status") String status,
                                   @Param("keyword") String keyword,
                                   @Param("isTest") Boolean isTest,
                                   @Param("offset") int offset,
                                   @Param("limit") int limit);

    /** 锁店铺行（状态变更串行化，防两个管理员同时改状态）。 */
    ShopStatusRow selectShopForUpdate(@Param("shopId") long shopId);

    /** 单店（管理端视角，字段与列表一致）：用于"改完立刻回完整对象"与"资质页 404 判定"。 */
    ShopAdminRow selectShop(@Param("shopId") long shopId);

    /**
     * 带源状态谓词的状态更新（与商品审核同款双保险）。
     *
     * @return 受影响行数；0 = 已被并发修改（调用方报 409）
     */
    int updateShopStatus(@Param("shopId") long shopId,
                         @Param("from") String from,
                         @Param("to") String to);

    /** 店铺审核流水（{@code shop_audit_log}）：业务侧可查的流转记录。 */
    int insertShopAuditLog(@Param("shopId") long shopId,
                           @Param("actorUserId") long actorUserId,
                           @Param("action") String action,
                           @Param("fromStatus") String fromStatus,
                           @Param("toStatus") String toStatus,
                           @Param("note") String note);

    /** 某店铺的资质文件（含已审与待审）。 */
    List<QualificationRow> selectQualifications(@Param("shopId") long shopId);

    /** 锁单份资质（并发审核串行化）。 */
    QualificationRow selectQualificationForUpdate(@Param("shopId") long shopId,
                                                  @Param("docId") long docId);

    /**
     * 带源状态谓词的资质审核结果写入。
     *
     * @return 受影响行数；0 = 已被并发处理（调用方报 409）
     */
    int updateQualificationReview(@Param("docId") long docId,
                                  @Param("reviewStatus") String reviewStatus,
                                  @Param("reviewedBy") long reviewedBy,
                                  @Param("note") String note);

    /** 管理端店铺行。 */
    @Data
    class ShopAdminRow {
        private Long id;
        private String shopNo;
        private String name;
        private String entityType;
        private String status;
        private String levelCode;
        private String city;
        private Integer foundedYear;
        private Boolean isTest;
        private Long ownerUserId;
        private String ownerUserNo;
        private String ownerNickname;
        /** 未软删作品数 */
        private Integer productCount;
        /** 待审资质文件数 */
        private Integer pendingQualifications;
        private LocalDateTime createdAt;
    }

    /** 状态变更所需的最小行。 */
    @Data
    class ShopStatusRow {
        private Long id;
        private String shopNo;
        private String name;
        private String status;
        private Boolean isTest;
        private Long ownerUserId;
    }

    /** 资质文件行。 */
    @Data
    class QualificationRow {
        private Long id;
        private Long shopId;
        /** license / artisan_cert / trademark / other */
        private String documentType;
        private String objectKey;
        private String documentNo;
        private LocalDate validUntil;
        /** pending / passed / rejected */
        private String reviewStatus;
        private Long reviewedBy;
        private LocalDateTime reviewedAt;
        private String reviewNote;
        private LocalDateTime createdAt;
    }
}
