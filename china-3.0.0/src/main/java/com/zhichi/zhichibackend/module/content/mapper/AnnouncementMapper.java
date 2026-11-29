package com.zhichi.zhichibackend.module.content.mapper;

import lombok.Data;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 平台公告数据访问（P6 · C 线）。
 *
 * <p>对应表 {@code platform_announcement}（既有表，不新增、不改结构）。
 * SQL 全部在 {@code resources/mapper/AnnouncementMapper.xml}，动态条件不进注解（项目约定）。
 *
 * <p>状态机以库注释为准：{@code draft / scheduled / published / withdrawn}；
 * 所有状态变更 SQL 都带<b>状态谓词</b>，由 SQL 层兜底并发与非法转换（项目既有做法）。
 */
@Mapper
public interface AnnouncementMapper {

    /** 条件分页总数。 */
    long count(@Param("q") AnnouncementQuery q);

    /** 条件分页（置顶优先，再按创建时间倒序）。 */
    List<AnnouncementRow> selectPage(@Param("q") AnnouncementQuery q,
                                     @Param("offset") int offset,
                                     @Param("limit") int limit);

    /** 按 id 取一条（含真实已读数）。 */
    AnnouncementRow selectById(@Param("id") long id);

    /**
     * 按状态分组计数（KPI 卡用）。
     *
     * <p>只读聚合，不做业务判断；empty 状态不返回行，由 Service 补 0。
     */
    List<StatusCount> countByStatus();

    /**
     * 全平台公告已读总条数（KPI "累计阅读"）。
     *
     * <p>库中没有 views 列，只取 {@code announcement_read} 的真实记录数，不虚构阅读量。
     */
    long countReads();

    /** 按投放定向分组计数（页面"定向分布"卡，只读聚合）。 */
    List<ScopeCount> countByScope();

    /** 新建。 */
    int insert(AnnouncementRow row);

    /**
     * 编辑内容字段。
     *
     * <p>{@code expectedStatus} 是编辑前的状态：SQL 带 {@code AND status = #{expectedStatus}}，
     * 并发下第二个请求影响 0 行 → Service 报 409（不会"覆盖掉别人刚发布的内容"）。
     */
    int updateContent(AnnouncementRow row);

    /** 发布：仅 draft / scheduled 可发布（带状态谓词）。 */
    int markPublished(@Param("id") long id,
                      @Param("publishedAt") LocalDateTime publishedAt);

    /** 定时发布到点自动生效：scheduled + 到点 → published。 */
    int flushDueScheduled(@Param("now") LocalDateTime now);

    /** 下架：仅 published / scheduled 可下架（带状态谓词）。 */
    int markWithdrawn(@Param("id") long id,
                      @Param("withdrawnAt") LocalDateTime withdrawnAt);

    /** 转草稿：仅 withdrawn 可转（带状态谓词）。 */
    int markDraft(@Param("id") long id);

    /** 删除：仅 draft / withdrawn 可删（带状态谓词）。物理删除，已读记录随外键级联。 */
    int deleteById(@Param("id") long id);

    /** 查询条件（服务端组装，不接受前端传排序/字段）。 */
    @Data
    class AnnouncementQuery {
        /** 状态过滤，null/空 = 全部 */
        private String status;
        private String type;
        private String audienceScope;
        /** 标题/正文模糊搜索 */
        private String keyword;
    }

    /** 行模型：与 {@code platform_announcement} 一一对应（readCount 为聚合列，不落库）。 */
    @Data
    class AnnouncementRow {
        private Long id;
        private String title;
        private String content;
        private String type;
        private String audienceScope;
        private Boolean isTop;
        private String status;
        private LocalDateTime scheduledAt;
        private LocalDateTime publishedAt;
        private LocalDateTime withdrawnAt;
        private Long createdBy;
        private LocalDateTime createdAt;
        /** 已读数：count(announcement_read)，只读聚合 */
        private Integer readCount;
        /** 更新时用于状态谓词，不落库 */
        private String expectedStatus;
    }

    /** 定向计数行。 */
    @Data
    class ScopeCount {
        private String audienceScope;
        private Integer cnt;
    }

    /** 状态计数行。 */
    @Data
    class StatusCount {
        private String status;
        private Integer cnt;
    }
}
