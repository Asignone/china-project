package com.zhichi.zhichibackend.module.content.service;

import com.zhichi.zhichibackend.common.audit.AdminAuditMapper;
import com.zhichi.zhichibackend.common.audit.AdminOperationLogger;
import com.zhichi.zhichibackend.common.auth.Identity;
import com.zhichi.zhichibackend.common.exception.BizException;
import com.zhichi.zhichibackend.common.exception.ErrorCode;
import com.zhichi.zhichibackend.module.content.dto.AnnouncementSaveRequest;
import com.zhichi.zhichibackend.module.content.mapper.AnnouncementMapper;
import com.zhichi.zhichibackend.module.content.mapper.AnnouncementMapper.AnnouncementRow;
import com.zhichi.zhichibackend.module.content.mapper.AnnouncementMapper.ScopeCount;
import com.zhichi.zhichibackend.module.content.mapper.AnnouncementMapper.StatusCount;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@link AnnouncementService} 单测（P6 · C 线，纯 JUnit，不加载 Spring、不连库）。
 *
 * <p>覆盖三类正确性：
 * <ol>
 *   <li>状态机：新建即发布 / 定时 / 草稿保持草稿 / 已发布不可直接编辑 / 仅草稿与已下架可删；</li>
 *   <li>入参：标题正文长度、枚举收敛（warn 这类页面遗留值一律 400）；</li>
 *   <li>并发兜底：SQL 影响 0 行时必须 409，不能假装成功。</li>
 * </ol>
 */
class AnnouncementServiceTest {

    private static final long ADMIN = 200L;

    private StubMapper mapper;
    private AnnouncementService service;

    @BeforeEach
    void setUp() {
        mapper = new StubMapper();
        service = new AnnouncementService(mapper, new AdminOperationLogger(new NoopAuditMapper(), identity()), identity());
    }

    @Test
    void create_withoutSchedule_publishesImmediately() {
        AnnouncementRow created = mapper.inserted(service.create(req("平台维护公告", "这是一条用于验证立即发布的公告正文。", null)).getId());

        assertEquals(AnnouncementService.PUBLISHED, created.getStatus());
        assertNotNull(created.getPublishedAt(), "立即发布应有发布时间");
        assertNull(created.getScheduledAt());
        assertEquals(ADMIN, created.getCreatedBy(), "创建人取服务端身份");
    }

    @Test
    void create_withFutureSchedule_isScheduled() {
        String future = LocalDateTime.now().plusDays(1).withNano(0).toString();
        AnnouncementRow created = mapper.inserted(service.create(req("定时公告验证", "这是一条用于验证定时发布的公告正文。", future)).getId());

        assertEquals(AnnouncementService.SCHEDULED, created.getStatus());
        assertNotNull(created.getScheduledAt());
        assertNull(created.getPublishedAt(), "定时未到点不应有发布时间");
    }

    @Test
    void create_rejectsTooShortTitleAndLegacyEnum() {
        BizException shortTitle = assertThrows(BizException.class,
                () -> service.create(req("短", "这是一条足够长的公告正文内容。", null)));
        assertEquals(ErrorCode.INVALID_PARAM, shortTitle.getErrorCode());

        AnnouncementSaveRequest bad = req("非法类型公告验证", "这是一条足够长的公告正文内容。", null);
        bad.setType("warn"); // 页面历史值，库注释里没有
        BizException e = assertThrows(BizException.class, () -> service.create(bad));
        assertEquals(ErrorCode.INVALID_PARAM, e.getErrorCode());
    }

    @Test
    void update_published_isRejected() {
        AnnouncementRow row = mapper.seed("已发布公告标题", AnnouncementService.PUBLISHED);
        BizException e = assertThrows(BizException.class,
                () -> service.update(row.getId(), req("改个标题试试看", "这是修改后的公告正文内容。", null)));
        assertEquals(ErrorCode.CONFLICT, e.getErrorCode());
    }

    @Test
    void update_draft_staysDraft() {
        AnnouncementRow row = mapper.seed("草稿公告标题", AnnouncementService.DRAFT);
        String future = LocalDateTime.now().plusDays(2).withNano(0).toString();
        service.update(row.getId(), req("草稿改标题试试", "这是草稿编辑后的公告正文内容。", future));

        AnnouncementRow after = mapper.inserted(row.getId());
        assertEquals(AnnouncementService.DRAFT, after.getStatus(), "草稿编辑后仍是草稿");
    }

    @Test
    void publish_thenPublishAgain_conflicts() {
        AnnouncementRow row = mapper.seed("待发布公告标题", AnnouncementService.DRAFT);
        assertEquals(AnnouncementService.PUBLISHED, service.publish(row.getId()).getStatus());

        BizException e = assertThrows(BizException.class, () -> service.publish(row.getId()));
        assertEquals(ErrorCode.CONFLICT, e.getErrorCode());
    }

    @Test
    void withdraw_restore_delete_followStateMachine() {
        AnnouncementRow row = mapper.seed("下架流程公告标题", AnnouncementService.PUBLISHED);

        assertEquals(AnnouncementService.WITHDRAWN, service.withdraw(row.getId()).getStatus());
        assertEquals(AnnouncementService.DRAFT, service.restore(row.getId()).getStatus());
        service.delete(row.getId());
        assertNull(mapper.rows.get(0), "草稿应可删除");
    }

    @Test
    void delete_published_isRejectedByStatusPredicate() {
        AnnouncementRow row = mapper.seed("不可删除的公告标题", AnnouncementService.PUBLISHED);
        BizException e = assertThrows(BizException.class, () -> service.delete(row.getId()));
        assertEquals(ErrorCode.CONFLICT, e.getErrorCode());
        assertNotNull(mapper.rows.get(0), "影响 0 行时不得删除");
    }

    @Test
    void list_flushesDueScheduledBeforeQuery() {
        mapper.seed("到点定时公告标题", AnnouncementService.SCHEDULED);
        service.list(null, null, null, null, 1, 20);
        assertTrue(mapper.flushCalled, "列表查询前必须先把到点定时置为已发布");
    }

    /* ---------------- 夹具 ---------------- */

    private static AnnouncementSaveRequest req(String title, String content, String scheduledAt) {
        AnnouncementSaveRequest r = new AnnouncementSaveRequest();
        r.setTitle(title);
        r.setContent(content);
        r.setType("notice");
        r.setAudienceScope("all");
        r.setIsTop(false);
        r.setScheduledAt(scheduledAt);
        return r;
    }

    private static Identity identity() {
        return new Identity() {
            @Override
            public long id() {
                return ADMIN;
            }

            @Override
            public String userNo() {
                return "A_ADMIN_0001";
            }

            @Override
            public List<String> roles() {
                return List.of("admin");
            }

            @Override
            public boolean hasRole(String role) {
                return "admin".equalsIgnoreCase(role);
            }

            @Override
            public String jti() {
                return "jti-test";
            }
        };
    }

    private static class NoopAuditMapper implements AdminAuditMapper {
        @Override
        public int insert(AuditRow row) {
            return 1;
        }
    }

    /** 内存桩：只实现被 Service 用到的语义（含状态谓词与影响行数）。 */
    private static class StubMapper implements AnnouncementMapper {

        final List<AnnouncementRow> rows = new ArrayList<>();
        boolean flushCalled = false;

        AnnouncementRow seed(String title, String status) {
            AnnouncementRow row = new AnnouncementRow();
            row.setId((long) (rows.size() + 1));
            row.setTitle(title);
            row.setContent("这是一条用于单测的公告正文内容。");
            row.setType("notice");
            row.setAudienceScope("all");
            row.setIsTop(false);
            row.setStatus(status);
            row.setCreatedAt(LocalDateTime.now());
            row.setReadCount(0);
            rows.add(row);
            return row;
        }

        AnnouncementRow inserted(long id) {
            return rows.stream().filter(r -> r.getId() != null && r.getId() == id).findFirst().orElse(null);
        }

        @Override
        public long count(AnnouncementQuery q) {
            return rows.size();
        }

        @Override
        public List<AnnouncementRow> selectPage(AnnouncementQuery q, int offset, int limit) {
            return new ArrayList<>(rows);
        }

        @Override
        public AnnouncementRow selectById(long id) {
            return rows.stream().filter(r -> r.getId() == id).findFirst().orElse(null);
        }

        @Override
        public List<StatusCount> countByStatus() {
            return List.of();
        }

        @Override
        public long countReads() {
            return 0;
        }

        @Override
        public List<ScopeCount> countByScope() {
            return List.of();
        }

        @Override
        public int insert(AnnouncementRow row) {
            row.setId((long) (rows.size() + 1));
            row.setCreatedAt(LocalDateTime.now());
            row.setReadCount(0);
            rows.add(row);
            return 1;
        }

        @Override
        public int updateContent(AnnouncementRow row) {
            AnnouncementRow cur = selectById(row.getId());
            if (cur == null || !cur.getStatus().equals(row.getExpectedStatus())) {
                return 0;
            }
            cur.setTitle(row.getTitle());
            cur.setContent(row.getContent());
            cur.setType(row.getType());
            cur.setAudienceScope(row.getAudienceScope());
            cur.setIsTop(row.getIsTop());
            cur.setStatus(row.getStatus());
            cur.setScheduledAt(row.getScheduledAt());
            cur.setPublishedAt(row.getPublishedAt());
            cur.setWithdrawnAt(row.getWithdrawnAt());
            return 1;
        }

        @Override
        public int markPublished(long id, LocalDateTime publishedAt) {
            AnnouncementRow cur = selectById(id);
            if (cur == null || !(AnnouncementService.DRAFT.equals(cur.getStatus())
                    || AnnouncementService.SCHEDULED.equals(cur.getStatus()))) {
                return 0;
            }
            cur.setStatus(AnnouncementService.PUBLISHED);
            cur.setPublishedAt(publishedAt);
            return 1;
        }

        @Override
        public int flushDueScheduled(LocalDateTime now) {
            flushCalled = true;
            return 0;
        }

        @Override
        public int markWithdrawn(long id, LocalDateTime withdrawnAt) {
            AnnouncementRow cur = selectById(id);
            if (cur == null || !(AnnouncementService.PUBLISHED.equals(cur.getStatus())
                    || AnnouncementService.SCHEDULED.equals(cur.getStatus()))) {
                return 0;
            }
            cur.setStatus(AnnouncementService.WITHDRAWN);
            cur.setWithdrawnAt(withdrawnAt);
            return 1;
        }

        @Override
        public int markDraft(long id) {
            AnnouncementRow cur = selectById(id);
            if (cur == null || !AnnouncementService.WITHDRAWN.equals(cur.getStatus())) {
                return 0;
            }
            cur.setStatus(AnnouncementService.DRAFT);
            cur.setScheduledAt(null);
            return 1;
        }

        @Override
        public int deleteById(long id) {
            AnnouncementRow cur = selectById(id);
            if (cur == null || !(AnnouncementService.DRAFT.equals(cur.getStatus())
                    || AnnouncementService.WITHDRAWN.equals(cur.getStatus()))) {
                return 0;
            }
            rows.set(rows.indexOf(cur), null);
            return 1;
        }
    }
}
