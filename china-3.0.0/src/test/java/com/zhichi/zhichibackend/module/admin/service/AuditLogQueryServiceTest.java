package com.zhichi.zhichibackend.module.admin.service;

import com.zhichi.zhichibackend.common.api.PageResult;
import com.zhichi.zhichibackend.common.audit.AdminAuditQueryMapper;
import com.zhichi.zhichibackend.common.exception.BizException;
import com.zhichi.zhichibackend.common.exception.ErrorCode;
import com.zhichi.zhichibackend.module.admin.dto.AuditLogQuery;
import com.zhichi.zhichibackend.module.admin.vo.AdminAuditLogVO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * {@link AuditLogQueryService} 单测（P3 · 审计查询台 / L2）。
 *
 * <p>审计台是"追责入口"，错一次就失去证据价值，因此重点在四件事：
 * <ol>
 *   <li><b>时间语义</b>：只给日期时 from 补 00:00、to 补 23:59:59.999，否则"查今天"会漏掉今天；</li>
 *   <li><b>区间校验</b>：from 晚于 to 直接 400，不返回空集糊弄；</li>
 *   <li><b>空集短路</b>：total=0 不执行分页查询；</li>
 *   <li><b>原样返回</b>：before/after 是写入时已脱敏的文本，读侧不再加工。</li>
 * </ol>
 */
class AuditLogQueryServiceTest {

    private StubMapper mapper;
    private AuditLogQueryService service;

    @BeforeEach
    void setUp() {
        mapper = new StubMapper();
        service = new AuditLogQueryService(mapper);
    }

    @Test
    @DisplayName("只给日期：from 补 00:00:00，to 补 23:59:59.999")
    void dateOnlyBoundsExpanded() {
        AuditLogQuery query = new AuditLogQuery();
        query.setFrom("2026-11-13");
        query.setTo("2026-11-13");
        mapper.total = 0;

        service.list(query);

        assertThat(query.getFrom()).isEqualTo(LocalDateTime.of(2026, 11, 13, 0, 0, 0));
        assertThat(query.getTo()).isEqualTo(LocalDateTime.of(2026, 11, 13, 23, 59, 59, 999_000_000));
        assertThat(mapper.lastFrom).isEqualTo(query.getFrom());
        assertThat(mapper.lastTo).isEqualTo(query.getTo());
    }

    @Test
    @DisplayName("带时分秒：原样使用；ISO 的 T 分隔符也接受")
    void datetimeAccepted() {
        AuditLogQuery q1 = new AuditLogQuery();
        q1.setFrom("2026-11-13 09:30:00");
        assertThat(q1.getFrom()).isEqualTo(LocalDateTime.of(2026, 11, 13, 9, 30, 0));

        AuditLogQuery q2 = new AuditLogQuery();
        q2.setFrom("2026-11-13T09:30:15");
        assertThat(q2.getFrom()).isEqualTo(LocalDateTime.of(2026, 11, 13, 9, 30, 15));

        AuditLogQuery q3 = new AuditLogQuery();
        q3.setFrom("2026-11-13 09:30");
        assertThat(q3.getFrom()).isEqualTo(LocalDateTime.of(2026, 11, 13, 9, 30, 0));
    }

    @Test
    @DisplayName("时间格式非法：400 并点明支持的格式")
    void illegalDatetimeRejected() {
        AuditLogQuery query = new AuditLogQuery();

        BizException e = assertThrows(BizException.class, () -> query.setFrom("2026/11/13"));

        assertThat(e.getErrorCode()).isEqualTo(ErrorCode.INVALID_PARAM);
        assertThat(e.getMessage()).contains("yyyy-MM-dd");
    }

    @Test
    @DisplayName("区间倒置：from 晚于 to → 400，且不查库")
    void reversedRangeRejected() {
        AuditLogQuery query = new AuditLogQuery();
        query.setFrom("2026-11-14");
        query.setTo("2026-11-13");

        BizException e = assertThrows(BizException.class, () -> service.list(query));

        assertThat(e.getErrorCode()).isEqualTo(ErrorCode.INVALID_PARAM);
        assertThat(mapper.countCalls).isZero();
    }

    @Test
    @DisplayName("空集：total=0 时不执行分页查询")
    void emptySkipsPageQuery() {
        mapper.total = 0;

        PageResult<AdminAuditLogVO> page = service.list(new AuditLogQuery());

        assertThat(page.getTotal()).isZero();
        assertThat(page.getList()).isEmpty();
        assertThat(mapper.selectCalls).isZero();
    }

    @Test
    @DisplayName("筛选下推 + 字段映射：动作/对象/操作人原样传给 SQL，before/after 不解码")
    void filtersPassThroughAndMap() {
        AuditLogQuery query = new AuditLogQuery();
        query.setAction("product.audit");
        query.setTargetType("product");
        query.setTargetId("P1001");
        query.setActorUserId(119L);
        query.setPage(2);
        query.setPageSize(10);
        mapper.total = 11;
        mapper.rows = List.of(row());

        PageResult<AdminAuditLogVO> page = service.list(query);

        assertThat(mapper.lastAction).isEqualTo("product.audit");
        assertThat(mapper.lastTargetType).isEqualTo("product");
        assertThat(mapper.lastTargetId).isEqualTo("P1001");
        assertThat(mapper.lastActorUserId).isEqualTo(119L);
        assertThat(mapper.lastOffset).isEqualTo(10);
        assertThat(mapper.lastLimit).isEqualTo(10);

        AdminAuditLogVO vo = page.getList().get(0);
        assertThat(vo.getAction()).isEqualTo("product.audit");
        assertThat(vo.getActorUserNo()).isEqualTo("T100003");
        assertThat(vo.getBeforeJson()).isEqualTo("{\"status\":\"pending\"}");
        assertThat(vo.getAfterJson()).isEqualTo("{\"status\":\"on_sale\"}");
        assertThat(page.getTotal()).isEqualTo(11);
    }

    @Test
    @DisplayName("分页夹取：page<1 → 1，page_size>100 → 100")
    void pageNormalized() {
        AuditLogQuery query = new AuditLogQuery();
        query.setPage(-3);
        query.setPageSize(500);
        mapper.total = 0;

        PageResult<AdminAuditLogVO> page = service.list(query);

        assertThat(page.getPage()).isEqualTo(1);
        assertThat(page.getPageSize()).isEqualTo(100);
    }

    /* ============================================================ */

    private static AdminAuditQueryMapper.AuditLogRow row() {
        AdminAuditQueryMapper.AuditLogRow r = new AdminAuditQueryMapper.AuditLogRow();
        r.setId(1L);
        r.setActorUserId(119L);
        r.setActorUserNo("T100003");
        r.setActorNickname("平台管理员");
        r.setAction("product.audit");
        r.setTargetType("product");
        r.setTargetId("P1001");
        r.setBeforeJson("{\"status\":\"pending\"}");
        r.setAfterJson("{\"status\":\"on_sale\"}");
        r.setIp("");
        r.setUa("");
        r.setCreatedAt(LocalDateTime.now());
        return r;
    }

    private static class StubMapper implements AdminAuditQueryMapper {

        long total;
        List<AuditLogRow> rows = new ArrayList<>();
        int countCalls;
        int selectCalls;
        int lastOffset = -1;
        int lastLimit = -1;
        String lastAction;
        String lastTargetType;
        String lastTargetId;
        Long lastActorUserId;
        LocalDateTime lastFrom;
        LocalDateTime lastTo;

        @Override
        public long countLogs(String action, String targetType, String targetId,
                              Long actorUserId, LocalDateTime from, LocalDateTime to) {
            countCalls++;
            lastAction = action;
            lastTargetType = targetType;
            lastTargetId = targetId;
            lastActorUserId = actorUserId;
            lastFrom = from;
            lastTo = to;
            return total;
        }

        @Override
        public List<AuditLogRow> selectLogs(String action, String targetType, String targetId,
                                            Long actorUserId, LocalDateTime from, LocalDateTime to,
                                            int offset, int limit) {
            selectCalls++;
            lastOffset = offset;
            lastLimit = limit;
            return rows;
        }
    }
}
