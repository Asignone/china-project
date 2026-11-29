package com.zhichi.zhichibackend.module.admin.mapper;

import lombok.Data;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 平台后台 · 售后单数据访问（读侧 + 计数）。
 *
 * <p><b>为什么不直接复用 {@code AftersaleMapper.selectAll()}</b>：
 * 那条语句为小程序设计——{@code List} 全量返回、无筛选、无分页、无买家列。
 * 后台需要"按状态/类型/店铺/时间窗筛 + 分页 + 显示买家"，条件不同、代价不同（后台数据量会长期增长），
 * 硬改会让 C 端契约跟着变。这里新增一份后台口径的查询。
 *
 * <p><b>写只在 {@code AftersaleService} 里</b>：状态流转（含非退款边白名单）与业务流水由该服务负责，
 * 后台控制器直接调用它，不在这里复制状态机。
 */
@Mapper
public interface AdminAftersaleMapper {

    long countAftersales(@Param("status") String status,
                         @Param("type") String type,
                         @Param("keyword") String keyword,
                         @Param("shopId") Long shopId,
                         @Param("createdFrom") LocalDateTime createdFrom,
                         @Param("createdTo") LocalDateTime createdTo);

    List<Row> selectAftersales(@Param("status") String status,
                               @Param("type") String type,
                               @Param("keyword") String keyword,
                               @Param("shopId") Long shopId,
                               @Param("createdFrom") LocalDateTime createdFrom,
                               @Param("createdTo") LocalDateTime createdTo,
                               @Param("offset") int offset,
                               @Param("limit") int limit);

    List<StatusCount> countByStatus();

    @Data
    class Row {
        private Long id;
        private String aftersaleNo;
        private String orderNo;
        private String shopName;
        private Long shopId;
        private String buyerNickname;
        private String type;
        private String reasonCode;
        private String description;
        private BigDecimal requestedAmount;
        private BigDecimal approvedAmount;
        private String status;
        private LocalDateTime createdAt;
        private LocalDateTime resolvedAt;
        /** 从创建到"现在（或结案时刻）"的小时数，用于识别长期挂单 */
        private Long agingHours;
    }

    @Data
    class StatusCount {
        private String status;
        private Long total;
    }
}
