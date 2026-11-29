package com.zhichi.zhichibackend.module.content.mapper;

import lombok.Data;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 运营活动数据访问（P6 · C 线）。
 *
 * <p>对应既有 3 张表：{@code operation_activity} / {@code activity_application} / {@code activity_result}，
 * 不新增、不改结构。SQL 全部在 {@code resources/mapper/ActivityMapper.xml}。
 *
 * <p>状态取值以库注释为准：{@code draft / enrolling / online / ended}；
 * 流转 SQL 一律带源状态谓词，非法或并发重复流转影响 0 行 → Service 报 409。
 */
@Mapper
public interface ActivityMapper {

    /* ---------------- 活动本体 ---------------- */

    long count(@Param("q") ActivityQuery q);

    List<ActivityRow> selectPage(@Param("q") ActivityQuery q,
                                 @Param("offset") int offset,
                                 @Param("limit") int limit);

    ActivityRow selectById(@Param("id") long id);

    /** 按状态分组计数（KPI 卡用）。 */
    List<StatusCount> countByStatus();

    /** 新建活动（编号由 Service 生成，唯一键兜底）。 */
    int insert(ActivityRow row);

    /** 编辑活动；不修改 status / activity_no / created_by。 */
    int update(ActivityRow row);

    /** 状态流转：{@code expectedStatus} 为源状态，影响 0 行表示并发或非法转换。 */
    int updateStatus(@Param("id") long id,
                     @Param("expectedStatus") String expectedStatus,
                     @Param("status") String status);

    /** 删除：仅 draft / ended（库外键会把报名记录级联删掉，属既有规则）。 */
    int deleteById(@Param("id") long id);

    /** 活动编号序列（与入驻申请同源：UUID_SHORT）。 */
    String selectSequence();

    /* ---------------- 活动报名 ---------------- */

    /** 某活动的报名清单（含店铺名/店铺编号）。 */
    List<ApplicationRow> selectApplications(@Param("activityId") long activityId);

    ApplicationRow selectApplication(@Param("activityId") long activityId,
                                     @Param("id") long id);

    int countApplications(@Param("activityId") long activityId);

    int countApprovedApplications(@Param("activityId") long activityId);

    /** 全平台待审报名数（KPI 用，只读聚合）。 */
    int countPendingApplications();

    int insertApplication(ApplicationRow row);

    /** 审核单条：仅 pending 可审（带状态谓词）。 */
    int reviewApplication(@Param("activityId") long activityId,
                          @Param("id") long id,
                          @Param("status") String status,
                          @Param("reviewNote") String reviewNote,
                          @Param("reviewedAt") LocalDateTime reviewedAt);

    /** 批量审核：仅 pending 生效，返回实际更新行数（并发下可能小于入参条数）。 */
    int batchReview(@Param("activityId") long activityId,
                    @Param("ids") List<Long> ids,
                    @Param("status") String status,
                    @Param("reviewNote") String reviewNote,
                    @Param("reviewedAt") LocalDateTime reviewedAt);

    /* ---------------- 活动效果 ---------------- */

    ResultRow selectResult(@Param("activityId") long activityId);

    /** 一对一写效果数据（{@code activity_result} 主键即 activity_id）。 */
    int upsertResult(ResultRow row);

    /* ---------------- 行模型 / 查询条件 ---------------- */

    @Data
    class ActivityQuery {
        private String status;
        /** 标题/编号模糊搜索 */
        private String keyword;
    }

    @Data
    class ActivityRow {
        private Long id;
        private String activityNo;
        private String title;
        private String activityType;
        private String description;
        private String bannerKey;
        private LocalDateTime startsAt;
        private LocalDateTime endsAt;
        private String status;
        private Integer slots;
        private BigDecimal minDiscount;
        private Long createdBy;
        private LocalDateTime createdAt;
    }

    @Data
    class ApplicationRow {
        private Long id;
        private Long activityId;
        private Long shopId;
        private String status;
        private Integer worksCount;
        private BigDecimal discount;
        private String reviewNote;
        private LocalDateTime appliedAt;
        private LocalDateTime reviewedAt;
        /** 关联店铺展示字段（shop 表，只读） */
        private String shopName;
        private String shopNo;
    }

    @Data
    class ResultRow {
        private Long activityId;
        private BigDecimal gmv;
        private Integer orderCount;
        private Integer buyerCount;
        private String note;
        private LocalDateTime collectedAt;
    }

    @Data
    class StatusCount {
        private String status;
        private Integer cnt;
    }
}
