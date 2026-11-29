package com.zhichi.zhichibackend.common.audit;

import lombok.Data;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 后台操作审计 · <b>只读</b>查询（P3 · 审计查询台）。
 *
 * <p><b>为什么单独一个 Mapper</b>：{@link AdminAuditMapper} 的契约是"只有 insert，没有
 * update / delete / 分页查询"（§5.6「审计不可改不可删」）。若在它上面加分页查询，
 * 那个"插入专用"的承诺就无法再用"看接口方法"来验证。因此读能力单独放在这里，
 * 写入面与读取面在类型系统层面分开。
 *
 * <p><b>本接口同样没有 update / delete</b>，只有两条 select。
 */
@Mapper
public interface AdminAuditQueryMapper {

    /** 命中总数。 */
    long countLogs(@Param("action") String action,
                   @Param("targetType") String targetType,
                   @Param("targetId") String targetId,
                   @Param("actorUserId") Long actorUserId,
                   @Param("from") LocalDateTime from,
                   @Param("to") LocalDateTime to);

    /** 分页查询，按时间倒序（最新在前）。 */
    List<AuditLogRow> selectLogs(@Param("action") String action,
                                 @Param("targetType") String targetType,
                                 @Param("targetId") String targetId,
                                 @Param("actorUserId") Long actorUserId,
                                 @Param("from") LocalDateTime from,
                                 @Param("to") LocalDateTime to,
                                 @Param("offset") int offset,
                                 @Param("limit") int limit);

    /** 审计行 + 操作人最小信息（编号/昵称），不含任何 PII。 */
    @Data
    class AuditLogRow {
        private Long id;
        private Long actorUserId;
        private String actorUserNo;
        private String actorNickname;
        /** 动作码：application.decide / product.audit / user.disable … */
        private String action;
        private String targetType;
        private String targetId;
        /** 已脱敏的 JSON 文本（写入时即脱敏，读侧不再加工） */
        private String beforeJson;
        private String afterJson;
        private String ip;
        private String ua;
        private LocalDateTime createdAt;
    }
}
