package com.zhichi.zhichibackend.common.audit;

import lombok.Data;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;

/**
 * 后台操作审计数据访问（T0-7）。
 *
 * <p>只有 {@code insert}，<b>没有</b> update / delete / 分页查询——审计记录写入后不可改、不可删
 * （§5.6）。SQL 全部在 {@code resources/mapper/AdminAuditMapper.xml}，动态条件不进注解（项目约定）。
 */
@Mapper
public interface AdminAuditMapper {

    /**
     * 写入一条审计记录。
     *
     * <p>调用方负责保证 {@code beforeJson}/{@code afterJson} 已脱敏（见
     * {@link AdminOperationLogger} 的掩码规则），本层不做二次加工，也不落任何明文。
     *
     * @return 受影响行数（恒为 1；外键失败会抛异常，由 {@code logRequired} 传播）
     */
    int insert(AuditRow row);

    /** 行模型：与 {@code admin_operation_log} 表结构一一对应。 */
    @Data
    class AuditRow {
        private Long id;
        private Long actorUserId;
        private String action;
        private String targetType;
        private String targetId;
        /** 变更前快照（JSON 文本，已脱敏）；无则 null。 */
        private String beforeJson;
        /** 变更后快照（JSON 文本，已脱敏）；无则 null。 */
        private String afterJson;
        private String ip;
        private String ua;
        private LocalDateTime createdAt;
    }
}
