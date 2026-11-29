package com.zhichi.zhichibackend.module.admin.service;

import com.zhichi.zhichibackend.common.api.PageResult;
import com.zhichi.zhichibackend.common.audit.AdminOperationLogger;
import com.zhichi.zhichibackend.common.auth.Identity;
import com.zhichi.zhichibackend.common.exception.BizException;
import com.zhichi.zhichibackend.module.admin.dto.AdminDisputeQuery;
import com.zhichi.zhichibackend.module.admin.mapper.AdminDisputeMapper;
import com.zhichi.zhichibackend.module.admin.vo.AdminDisputeVO;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 平台后台 · 争议仲裁。
 *
 * <p><b>本模块的能力边界（重要）</b>：
 * <ul>
 *   <li><b>可读</b>：争议单列表/详情、买家主张、商家答辩、往来备注、时间线、证据；</li>
 *   <li><b>可写</b>：追加仲裁备注（{@code dispute_note} + {@code dispute_timeline}），
 *       这是过程记录，不改变任何业务结果；</li>
 *   <li><b>不可写</b>：裁决结论（{@code verdict_code}）、退款金额（{@code refund_amount}）、
 *       结案时间。原因：裁决必然产生退款，而退款执行按 D-07（支付未接入）与
 *       D-08/P-06（双人复核未设计）仍被硬阻塞。把"裁决已完成、应退 X 元"写进库却退不出钱，
 *       会让买家看到虚假进展——比不提供按钮更糟。因此这里显式返回
 *       {@code verdictAvailable=false} 与原因，前端据此禁用并说明。</li>
 * </ul>
 *
 * <p>备注写入与审计同事务：审计失败即回滚，不留"写了备注但查不到操作人"的记录。
 */
@Service
public class AdminDisputeService {

    private static final Logger log = LoggerFactory.getLogger(AdminDisputeService.class);

    private static final String ACTION_NOTE = "dispute.note";
    private static final String TARGET_TYPE = "dispute_case";
    private static final String EVENT_NOTE = "arbitration_note";
    private static final Set<String> TAGS = Set.of("note", "intervention", "request_evidence");
    private static final Set<String> NOTE_FIELDS = Set.of("content", "tag");
    private static final int MAX_CONTENT = 1024;

    /** 裁决被阻塞的说明（与 {@code AftersaleService} 的退款说明保持同一口径）。 */
    private static final String VERDICT_BLOCKED =
            "裁决需同时产生退款，退款执行待支付接入与双人复核设计，当前不可用；"
                    + "可先在备注中记录处理意见，由财务按线下流程跟进";

    private final AdminDisputeMapper mapper;
    private final AdminOperationLogger auditLogger;
    private final Identity identity;

    public AdminDisputeService(AdminDisputeMapper mapper, AdminOperationLogger auditLogger,
                               Identity identity) {
        this.mapper = mapper;
        this.auditLogger = auditLogger;
        this.identity = identity;
    }

    public PageResult<AdminDisputeVO> list(AdminDisputeQuery query) {
        long total = mapper.countDisputes(query.getStatus(), query.getKeyword(),
                query.fromTime(), query.toTimeExclusive());
        List<AdminDisputeMapper.Row> rows = mapper.selectDisputes(query.getStatus(),
                query.getKeyword(), query.fromTime(), query.toTimeExclusive(),
                query.offset(), query.getPageSize());

        List<AdminDisputeVO> list = new ArrayList<>(rows.size());
        for (AdminDisputeMapper.Row row : rows) {
            list.add(toVO(row));
        }
        return PageResult.of(list, total, query.getPage(), query.getPageSize());
    }

    public AdminDisputeVO detail(String no) {
        AdminDisputeMapper.Row row = requireCase(no);
        AdminDisputeVO vo = toVO(row);

        vo.setNotes(mapper.selectNotes(row.getId()).stream().map(r -> {
            AdminDisputeVO.NoteVO note = new AdminDisputeVO.NoteVO();
            note.setId(r.getId());
            note.setActorUserId(r.getActorUserId());
            note.setActorNickname(r.getActorNickname());
            note.setTag(r.getTag());
            note.setContent(r.getContent());
            note.setCreatedAt(r.getCreatedAt());
            return note;
        }).toList());

        vo.setTimeline(mapper.selectTimeline(row.getId()).stream().map(r -> {
            AdminDisputeVO.TimelineVO item = new AdminDisputeVO.TimelineVO();
            item.setId(r.getId());
            item.setActorUserId(r.getActorUserId());
            item.setEventCode(r.getEventCode());
            item.setContent(r.getContent());
            item.setCreatedAt(r.getCreatedAt());
            return item;
        }).toList());

        vo.setEvidence(mapper.selectEvidence(row.getId()).stream().map(r -> {
            AdminDisputeVO.EvidenceVO item = new AdminDisputeVO.EvidenceVO();
            item.setId(r.getId());
            item.setSubmitterUserId(r.getSubmitterUserId());
            item.setObjectKey(r.getObjectKey());
            item.setEvidenceType(r.getEvidenceType());
            item.setNote(r.getNote());
            item.setCreatedAt(r.getCreatedAt());
            return item;
        }).toList());

        return vo;
    }

    /** 状态计数：reviewing / resolved / closed 全量，缺省 0。 */
    public Map<String, Long> statusCounts() {
        Map<String, Long> counts = new LinkedHashMap<>();
        counts.put("reviewing", 0L);
        counts.put("resolved", 0L);
        counts.put("closed", 0L);
        for (AdminDisputeMapper.StatusCount row : mapper.countByStatus()) {
            counts.put(row.getStatus(), row.getTotal() == null ? 0L : row.getTotal());
        }
        return counts;
    }

    /**
     * 追加仲裁备注。
     *
     * <p>为什么不接受 {@code actor_user_id}：操作人只来自登录态，
     * 请求体出现该字段直接 400（同订单风控备注的口径）。
     */
    @Transactional
    public AdminDisputeVO.NoteVO addNote(String no, Map<String, Object> body) {
        if (body == null || body.isEmpty()) {
            throw BizException.invalidParam("请求体不能为空");
        }
        for (String key : body.keySet()) {
            if (!NOTE_FIELDS.contains(key)) {
                throw BizException.invalidParam("不支持的字段：" + key);
            }
        }
        String content = body.get("content") instanceof String raw ? raw.trim() : "";
        if (content.isEmpty()) {
            throw BizException.invalidParam("content 不能为空");
        }
        if (content.length() > MAX_CONTENT) {
            throw BizException.invalidParam("content 不能超过 " + MAX_CONTENT + " 个字符");
        }
        String tag = "note";
        if (body.get("tag") != null) {
            if (!(body.get("tag") instanceof String rawTag) || !TAGS.contains(rawTag.trim())) {
                throw BizException.invalidParam("不支持的备注标签");
            }
            tag = rawTag.trim();
        }

        AdminDisputeMapper.Row row = requireCase(no);
        if ("closed".equals(row.getStatus())) {
            throw new BizException(com.zhichi.zhichibackend.common.exception.ErrorCode.CONFLICT,
                    "争议已关闭，不能再追加备注");
        }

        long actorId = identity.id();
        mapper.insertNote(row.getId(), actorId, tag, content);
        mapper.insertTimeline(row.getId(), actorId, EVENT_NOTE, content);

        auditLogger.logRequired(ACTION_NOTE, TARGET_TYPE, row.getDisputeNo(), null,
                Map.of("tag", tag, "content", content));
        log.info("仲裁备注 dispute={} tag={} actor={}", no, tag, actorId);

        List<AdminDisputeMapper.NoteRow> notes = mapper.selectNotes(row.getId());
        if (notes.isEmpty()) {
            throw BizException.notFound("仲裁备注");
        }
        AdminDisputeMapper.NoteRow saved = notes.get(notes.size() - 1);
        AdminDisputeVO.NoteVO vo = new AdminDisputeVO.NoteVO();
        vo.setId(saved.getId());
        vo.setActorUserId(saved.getActorUserId());
        vo.setActorNickname(saved.getActorNickname());
        vo.setTag(saved.getTag());
        vo.setContent(saved.getContent());
        vo.setCreatedAt(saved.getCreatedAt());
        return vo;
    }

    private AdminDisputeMapper.Row requireCase(String no) {
        if (no == null || no.isBlank()) {
            throw BizException.invalidParam("争议单号不能为空");
        }
        AdminDisputeMapper.Row row = mapper.selectByNo(no.trim());
        if (row == null) {
            throw BizException.notFound("争议单");
        }
        return row;
    }

    private static AdminDisputeVO toVO(AdminDisputeMapper.Row row) {
        AdminDisputeVO vo = new AdminDisputeVO();
        vo.setNo(row.getDisputeNo());
        vo.setStatus(row.getStatus());
        vo.setReasonCode(row.getReasonCode());
        vo.setBuyerClaim(row.getBuyerClaim());
        vo.setSellerReply(row.getSellerReply());
        vo.setVerdictCode(row.getVerdictCode());
        vo.setRefundAmount(row.getRefundAmount());
        vo.setVerdictNote(row.getVerdictNote());
        vo.setOrderNo(row.getOrderNo());
        vo.setAftersaleNo(row.getAftersaleNo());
        vo.setShopId(row.getShopId());
        vo.setShopName(row.getShopName());
        vo.setBuyerNickname(row.getBuyerNickname());
        vo.setAgingHours(row.getAgingHours());
        vo.setEscalatedAt(row.getEscalatedAt());
        vo.setCreatedAt(row.getCreatedAt());
        vo.setResolvedAt(row.getResolvedAt());
        vo.setClosedAt(row.getClosedAt());
        vo.setVerdictAvailable(false);
        vo.setVerdictBlockedReason(VERDICT_BLOCKED);
        return vo;
    }
}
