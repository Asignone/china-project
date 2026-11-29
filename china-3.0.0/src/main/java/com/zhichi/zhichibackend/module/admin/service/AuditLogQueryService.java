package com.zhichi.zhichibackend.module.admin.service;

import com.zhichi.zhichibackend.common.api.PageResult;
import com.zhichi.zhichibackend.common.audit.AdminAuditQueryMapper;
import com.zhichi.zhichibackend.common.exception.BizException;
import com.zhichi.zhichibackend.module.admin.dto.AuditLogQuery;
import com.zhichi.zhichibackend.module.admin.vo.AdminAuditLogVO;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;

/**
 * 审计查询台（P3 · 审计查询台）。
 *
 * <p><b>只读、无写入口</b>：本类没有任何 update / delete 方法，也不提供"清理过期审计"，
 * 与 §5.6「审计记录永不删除」一致。真正需要归档时属运维动作，不进业务接口。
 *
 * <p><b>PII</b>：审计内容在写入时已由 {@code AdminOperationLogger#maskSensitive} 脱敏，
 * 这里原样返回，不再做二次加工——同一份证据在不同出口必须长得一样。
 *
 * <p><b>排序</b>：固定 {@code created_at DESC, id DESC}，前端不做二次排序也能看到"最近发生了什么"。
 */
@Service
public class AuditLogQueryService {

    private final AdminAuditQueryMapper mapper;

    public AuditLogQueryService(AdminAuditQueryMapper mapper) {
        this.mapper = mapper;
    }

    /**
     * 审计记录分页。
     *
     * @param query 动作 / 对象 / 操作人 / 时间区间 / 分页
     */
    public PageResult<AdminAuditLogVO> list(AuditLogQuery query) {
        AuditLogQuery q = query == null ? new AuditLogQuery() : query;
        if (q.getFrom() != null && q.getTo() != null && q.getFrom().isAfter(q.getTo())) {
            throw BizException.invalidParam("起始时间不能晚于结束时间");
        }

        long total = mapper.countLogs(q.getAction(), q.getTargetType(), q.getTargetId(),
                q.getActorUserId(), q.getFrom(), q.getTo());
        if (total == 0) {
            return PageResult.of(List.of(), 0, q.getPage(), q.getPageSize());
        }

        List<AdminAuditQueryMapper.AuditLogRow> rows = mapper.selectLogs(
                q.getAction(), q.getTargetType(), q.getTargetId(),
                q.getActorUserId(), q.getFrom(), q.getTo(), q.offset(), q.getPageSize());
        List<AdminAuditLogVO> list = new ArrayList<>(rows.size());
        for (AdminAuditQueryMapper.AuditLogRow row : rows) {
            list.add(toVO(row));
        }
        return PageResult.of(list, total, q.getPage(), q.getPageSize());
    }

    private AdminAuditLogVO toVO(AdminAuditQueryMapper.AuditLogRow row) {
        AdminAuditLogVO vo = new AdminAuditLogVO();
        vo.setId(row.getId());
        vo.setActorUserId(row.getActorUserId());
        vo.setActorUserNo(row.getActorUserNo());
        vo.setActorNickname(row.getActorNickname());
        vo.setAction(row.getAction());
        vo.setTargetType(row.getTargetType());
        vo.setTargetId(row.getTargetId());
        vo.setBeforeJson(row.getBeforeJson());
        vo.setAfterJson(row.getAfterJson());
        vo.setIp(row.getIp());
        vo.setUa(row.getUa());
        vo.setCreatedAt(row.getCreatedAt());
        return vo;
    }
}
