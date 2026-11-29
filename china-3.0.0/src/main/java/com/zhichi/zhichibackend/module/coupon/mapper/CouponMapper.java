package com.zhichi.zhichibackend.module.coupon.mapper;

import lombok.Data;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 优惠券写侧（W6-3）：模板 / 适用范围 / 领取 / 店铺券策略。
 *
 * <p><b>防超发的唯一手段是"锁模板行 + 原子条件更新"</b>：
 * <ol>
 *   <li>领券前 {@link #selectTemplateForUpdate} 锁住模板行（同模板的领取被串行化，
 *       单人限领的 count 判断因此不会与并发抢跑）；</li>
 *   <li>发放总量用 {@link #incrementClaimed} 的条件 UPDATE 兜底
 *       （{@code WHERE total_quantity=0 OR claimed_count<total_quantity}），
 *       影响 0 行即"已发完"，不依赖先读后写的内存判断。</li>
 * </ol>
 *
 * <p><b>金额一律 BigDecimal</b>：模板门槛/减免/封顶都是 {@code decimal(12,×)}，
 * 用 double 会让"满 100 减 20"在边界上抖动。
 */
@Mapper
public interface CouponMapper {

    /* ---------------- 模板 ---------------- */

    TemplateRow selectTemplate(@Param("id") long id);

    /** 加行锁读（领券 / 改模板 / 删模板 必须用它，否则并发下会读到过期快照）。 */
    TemplateRow selectTemplateForUpdate(@Param("id") long id);

    Long selectIdByCode(@Param("couponCode") String couponCode);

    int insertTemplate(TemplateRow row);

    /** 全量更新可变字段（调用方已合并"未传保持原值"）。 */
    int updateTemplate(TemplateRow row);

    int updateEnabled(@Param("id") long id, @Param("enabled") boolean enabled);

    int deleteTemplate(@Param("id") long id);

    /**
     * 原子占用一个发放名额。
     *
     * @return 1 = 占用成功；0 = 已达发放总量（或模板不存在）
     */
    int incrementClaimed(@Param("id") long id);

    /* ---------------- 模板范围 ---------------- */

    List<ScopeRow> selectScopes(@Param("templateId") long templateId);

    int deleteScopes(@Param("templateId") long templateId);

    int insertScope(@Param("templateId") long templateId,
                    @Param("scopeType") String scopeType,
                    @Param("scopeRefId") long scopeRefId);

    /* ---------------- 我的券 ---------------- */

    int countUserCoupons(@Param("userId") long userId, @Param("templateId") long templateId);

    int insertUserCoupon(UserCouponRow row);

    Long selectUserCouponIdByNo(@Param("couponNo") String couponNo);

    UserCouponRow selectUserCoupon(@Param("id") long id);

    /* ---------------- 店铺券策略 ---------------- */

    Long selectShopIdByNo(@Param("shopNo") String shopNo);

    PolicyRow selectPolicy(@Param("shopId") long shopId, @Param("templateId") long templateId);

    /* ---------------- 读侧（P0-1） ---------------- */

    /**
     * 模板列表。
     *
     * @param userId        用于单人限领过滤；管理员传 null
     * @param onlyAvailable true = 只返回"启用 + 在有效期内 + 未发完 + 未超单人限领"
     */
    List<TemplateRow> selectTemplates(@Param("userId") Long userId,
                                      @Param("onlyAvailable") boolean onlyAvailable);

    /** 某个用户的全部券（含模板快照字段）；状态由服务层按 expires_at 动态推导。 */
    List<UserCouponDetailRow> selectUserCoupons(@Param("userId") long userId);

    /** 店铺已设置过的券策略（无记录 = 未设置，不返回）。 */
    List<PolicyRow> selectPoliciesByShop(@Param("shopId") long shopId);

    /** 批量取模板范围（列表用，避免 N+1）。 */
    List<ScopeRow> selectScopesByTemplateIds(@Param("templateIds") List<Long> templateIds);

    /** 批量取店铺策略范围（列表用）。 */
    List<ScopeRow> selectPolicyScopesByPolicyIds(@Param("policyIds") List<Long> policyIds);

    /** 幂等 upsert（uk_shop_tpl 兜底），随后用 {@link #selectPolicy} 回读 id。 */
    int upsertPolicy(@Param("shopId") long shopId,
                     @Param("templateId") long templateId,
                     @Param("accepted") boolean accepted,
                     @Param("minThreshold") BigDecimal minThreshold,
                     @Param("note") String note);

    List<ScopeRow> selectPolicyScopes(@Param("policyId") long policyId);

    int deletePolicyScopes(@Param("policyId") long policyId);

    int insertPolicyScope(@Param("policyId") long policyId,
                          @Param("scopeType") String scopeType,
                          @Param("scopeRefId") long scopeRefId);

    /* ---------------- 行对象 ---------------- */

    @Data
    class TemplateRow {
        private Long id;
        private String couponCode;
        private String name;
        private String couponType;
        private BigDecimal thresholdAmount;
        private BigDecimal discountValue;
        private String discountUnit;
        private BigDecimal maxDiscountAmount;
        private Integer totalQuantity;
        private Integer perUserLimit;
        private Integer claimedCount;
        private Integer usedCount;
        private String note;
        private LocalDateTime startsAt;
        private LocalDateTime endsAt;
        private Boolean enabled;
        private Long createdBy;
        private LocalDateTime createdAt;
        private LocalDateTime updatedAt;
    }

    @Data
    class ScopeRow {
        private Long id;
        private String scopeType;
        private Long scopeRefId;
        /** 批量查询时回填：该范围属于哪个模板 / 哪个店铺策略。 */
        private Long templateId;
        private Long policyId;
        /** 类目编码与名称（catalog_category 联查；product 类型无类目，保持 null）。 */
        private String scopeCode;
        private String scopeName;
    }

    @Data
    class UserCouponDetailRow {
        private Long id;
        private String couponNo;
        private Long userId;
        private Long couponTemplateId;
        private String status;
        private LocalDateTime claimedAt;
        private LocalDateTime usedAt;
        private LocalDateTime expiresAt;
        /* ---- 模板快照字段（联表带出） ---- */
        private String templateName;
        private String couponType;
        private BigDecimal thresholdAmount;
        private BigDecimal discountValue;
        private String discountUnit;
        private BigDecimal maxDiscountAmount;
        private String note;
        private LocalDateTime startsAt;
        private LocalDateTime endsAt;
        private Boolean enabled;
    }

    @Data
    class UserCouponRow {
        private Long id;
        private String couponNo;
        private Long userId;
        private Long couponTemplateId;
        private String status;
        private LocalDateTime claimedAt;
        private LocalDateTime usedAt;
        private Long usedOrderId;
        private LocalDateTime expiresAt;
    }

    @Data
    class PolicyRow {
        private Long id;
        private Long shopId;
        private Long couponTemplateId;
        private Boolean accepted;
        private BigDecimal minThreshold;
        private String note;
        private LocalDateTime updatedAt;
    }
}
