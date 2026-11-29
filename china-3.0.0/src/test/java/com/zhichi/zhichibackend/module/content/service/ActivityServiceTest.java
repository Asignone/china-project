package com.zhichi.zhichibackend.module.content.service;

import com.zhichi.zhichibackend.common.audit.AdminAuditMapper;
import com.zhichi.zhichibackend.common.audit.AdminOperationLogger;
import com.zhichi.zhichibackend.common.auth.Identity;
import com.zhichi.zhichibackend.common.exception.BizException;
import com.zhichi.zhichibackend.common.exception.ErrorCode;
import com.zhichi.zhichibackend.module.content.dto.ActivityApplicationCreateRequest;
import com.zhichi.zhichibackend.module.content.dto.ActivityResultRequest;
import com.zhichi.zhichibackend.module.content.dto.ActivitySaveRequest;
import com.zhichi.zhichibackend.module.content.dto.ApplicationReviewRequest;
import com.zhichi.zhichibackend.module.content.mapper.ActivityMapper;
import com.zhichi.zhichibackend.module.content.mapper.ActivityMapper.ActivityQuery;
import com.zhichi.zhichibackend.module.content.mapper.ActivityMapper.ActivityRow;
import com.zhichi.zhichibackend.module.content.mapper.ActivityMapper.ApplicationRow;
import com.zhichi.zhichibackend.module.content.mapper.ActivityMapper.ResultRow;
import com.zhichi.zhichibackend.module.content.mapper.ActivityMapper.StatusCount;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DuplicateKeyException;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@link ActivityService} 单测（P6 · C 线，纯 JUnit，不加载 Spring、不连库）。
 *
 * <p>覆盖：
 * <ul>
 *   <li>状态机：draft→enrolling→online→ended，非法边 409，ended 为终态；</li>
 *   <li>上线前置：至少 1 家报名审核通过（页面既有规则）；</li>
 *   <li>报名：仅 enrolling、席位上限、重复报名（唯一键 → 409）、驳回必须给理由、不可重复审核；</li>
 *   <li>效果回收：仅进行中可回收，回收即结束。</li>
 * </ul>
 */
class ActivityServiceTest {

    private static final long ADMIN = 200L;

    private StubMapper mapper;
    private ActivityService service;

    @BeforeEach
    void setUp() {
        mapper = new StubMapper();
        ActivityNoGenerator generator = new ActivityNoGenerator(mapper);
        service = new ActivityService(mapper, generator,
                new AdminOperationLogger(new NoopAuditMapper(), identity()), identity());
    }

    @Test
    void create_isDraftWithGeneratedNo() {
        ActivityRow created = mapper.find(service.create(req("秋日茶器季", "2026-11-20", "2026-11-27", 5)).getId());

        assertNotNull(created);
        assertEquals(ActivityService.DRAFT, created.getStatus(), "新建恒为筹备中");
        assertEquals("AC" + StubMapper.SEQ, created.getActivityNo());
        assertEquals(ADMIN, created.getCreatedBy());
        assertEquals(new BigDecimal("0.90"), created.getMinDiscount());
    }

    @Test
    void changeStatus_rejectsIllegalJump() {
        ActivityRow act = mapper.seed(ActivityService.DRAFT);
        BizException e = assertThrows(BizException.class,
                () -> service.changeStatus(act.getId(), ActivityService.ONLINE));
        assertEquals(ErrorCode.CONFLICT, e.getErrorCode());
    }

    @Test
    void changeStatus_onlineRequiresApprovedApplication() {
        ActivityRow act = mapper.seed(ActivityService.ENROLLING);
        BizException e = assertThrows(BizException.class,
                () -> service.changeStatus(act.getId(), ActivityService.ONLINE));
        assertEquals(ErrorCode.CONFLICT, e.getErrorCode());
        assertNotNull(e.getMessage());
        assertTrue(e.getMessage().contains("审核通过"));

        mapper.seedApplication(act.getId(), 1L, "approved");
        assertEquals(ActivityService.ONLINE, service.changeStatus(act.getId(), ActivityService.ONLINE).getStatus());
    }

    @Test
    void application_requiresEnrollingStatus() {
        ActivityRow act = mapper.seed(ActivityService.DRAFT);
        BizException e = assertThrows(BizException.class,
                () -> service.createApplication(act.getId(), application(1L)));
        assertEquals(ErrorCode.CONFLICT, e.getErrorCode());
    }

    @Test
    void application_rejectsWhenSlotsFull() {
        ActivityRow act = mapper.seed(ActivityService.ENROLLING);
        act.setSlots(1);
        mapper.seedApplication(act.getId(), 9L, "pending");

        BizException e = assertThrows(BizException.class,
                () -> service.createApplication(act.getId(), application(1L)));
        assertEquals(ErrorCode.CONFLICT, e.getErrorCode());
    }

    @Test
    void application_duplicateShop_conflicts() {
        ActivityRow act = mapper.seed(ActivityService.ENROLLING);
        mapper.duplicateOnInsert = true;

        BizException e = assertThrows(BizException.class,
                () -> service.createApplication(act.getId(), application(1L)));
        assertEquals(ErrorCode.CONFLICT, e.getErrorCode());
        assertTrue(e.getMessage().contains("已报名"));
    }

    @Test
    void review_rejectRequiresNote() {
        ActivityRow act = mapper.seed(ActivityService.ENROLLING);
        ApplicationRow app = mapper.seedApplication(act.getId(), 1L, "pending");

        ApplicationReviewRequest req = new ApplicationReviewRequest();
        req.setDecision("rejected");
        BizException e = assertThrows(BizException.class,
                () -> service.reviewApplication(act.getId(), app.getId(), req));
        assertEquals(ErrorCode.INVALID_PARAM, e.getErrorCode());
    }

    @Test
    void review_cannotRepeat() {
        ActivityRow act = mapper.seed(ActivityService.ENROLLING);
        ApplicationRow app = mapper.seedApplication(act.getId(), 1L, "approved");

        ApplicationReviewRequest req = new ApplicationReviewRequest();
        req.setDecision("approved");
        BizException e = assertThrows(BizException.class,
                () -> service.reviewApplication(act.getId(), app.getId(), req));
        assertEquals(ErrorCode.CONFLICT, e.getErrorCode());
    }

    @Test
    void collectResult_requiresOnlineThenEndsActivity() {
        ActivityRow act = mapper.seed(ActivityService.ENROLLING);

        ActivityResultRequest req = new ActivityResultRequest();
        req.setGmv(new BigDecimal("100.00"));
        req.setOrderCount(2);
        req.setBuyerCount(2);
        BizException e = assertThrows(BizException.class, () -> service.collectResult(act.getId(), req));
        assertEquals(ErrorCode.CONFLICT, e.getErrorCode());

        act.setStatus(ActivityService.ONLINE);
        assertEquals(ActivityService.ENDED, service.collectResult(act.getId(), req).getStatus());
        assertEquals(1, mapper.upsertResultCalls, "效果数据应写入 activity_result");
    }

    @Test
    void delete_onlineIsRejected() {
        ActivityRow act = mapper.seed(ActivityService.ONLINE);
        BizException e = assertThrows(BizException.class, () -> service.delete(act.getId()));
        assertEquals(ErrorCode.CONFLICT, e.getErrorCode());
        assertEquals(1, mapper.activities.size(), "影响 0 行时不得删除");
    }

    /* ---------------- 夹具 ---------------- */

    private static ActivitySaveRequest req(String title, String startsAt, String endsAt, int slots) {
        ActivitySaveRequest r = new ActivitySaveRequest();
        r.setTitle(title);
        r.setActivityType("festival");
        r.setDescription("单测活动");
        r.setStartsAt(startsAt);
        r.setEndsAt(endsAt);
        r.setSlots(slots);
        r.setMinDiscount(new BigDecimal("0.90"));
        return r;
    }

    private static ActivityApplicationCreateRequest application(Long shopId) {
        ActivityApplicationCreateRequest r = new ActivityApplicationCreateRequest();
        r.setShopId(shopId);
        r.setWorksCount(2);
        r.setDiscount(new BigDecimal("0.95"));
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

    /** 内存桩：还原表语义（状态谓词、唯一键、一对一效果）。 */
    private static class StubMapper implements ActivityMapper {

        static final String SEQ = "10000000000000000001";

        final List<ActivityRow> activities = new ArrayList<>();
        final List<ApplicationRow> applications = new ArrayList<>();
        final List<ResultRow> results = new ArrayList<>();
        boolean duplicateOnInsert = false;
        int upsertResultCalls = 0;

        ActivityRow seed(String status) {
            ActivityRow row = new ActivityRow();
            row.setId((long) (activities.size() + 1));
            row.setActivityNo("AC" + SEQ + activities.size());
            row.setTitle("单测活动");
            row.setActivityType("festival");
            row.setStartsAt(LocalDateTime.now());
            row.setEndsAt(LocalDateTime.now().plusDays(7));
            row.setStatus(status);
            row.setSlots(10);
            row.setMinDiscount(new BigDecimal("0.90"));
            row.setCreatedAt(LocalDateTime.now());
            activities.add(row);
            return row;
        }

        ApplicationRow seedApplication(long activityId, long shopId, String status) {
            ApplicationRow row = new ApplicationRow();
            row.setId((long) (applications.size() + 1));
            row.setActivityId(activityId);
            row.setShopId(shopId);
            row.setStatus(status);
            row.setWorksCount(1);
            row.setDiscount(BigDecimal.ZERO);
            row.setShopName("单测店铺");
            row.setShopNo("S" + shopId);
            row.setAppliedAt(LocalDateTime.now());
            applications.add(row);
            return row;
        }

        ActivityRow find(long id) {
            return activities.stream().filter(a -> a.getId() == id).findFirst().orElse(null);
        }

        @Override
        public long count(ActivityQuery q) {
            return activities.size();
        }

        @Override
        public List<ActivityRow> selectPage(ActivityQuery q, int offset, int limit) {
            return new ArrayList<>(activities);
        }

        @Override
        public ActivityRow selectById(long id) {
            return find(id);
        }

        @Override
        public List<StatusCount> countByStatus() {
            return List.of();
        }

        @Override
        public int insert(ActivityRow row) {
            row.setId((long) (activities.size() + 1));
            row.setStatus(ActivityService.DRAFT);
            row.setCreatedAt(LocalDateTime.now());
            activities.add(row);
            return 1;
        }

        @Override
        public int update(ActivityRow row) {
            ActivityRow cur = find(row.getId());
            if (cur == null) {
                return 0;
            }
            cur.setTitle(row.getTitle());
            cur.setActivityType(row.getActivityType());
            cur.setDescription(row.getDescription());
            cur.setBannerKey(row.getBannerKey());
            cur.setStartsAt(row.getStartsAt());
            cur.setEndsAt(row.getEndsAt());
            cur.setSlots(row.getSlots());
            cur.setMinDiscount(row.getMinDiscount());
            return 1;
        }

        @Override
        public int updateStatus(long id, String expectedStatus, String status) {
            ActivityRow cur = find(id);
            if (cur == null || !cur.getStatus().equals(expectedStatus)) {
                return 0;
            }
            cur.setStatus(status);
            return 1;
        }

        @Override
        public int deleteById(long id) {
            ActivityRow cur = find(id);
            if (cur == null
                    || !(ActivityService.DRAFT.equals(cur.getStatus()) || ActivityService.ENDED.equals(cur.getStatus()))) {
                return 0;
            }
            activities.remove(cur);
            applications.removeIf(a -> a.getActivityId() == id);
            return 1;
        }

        @Override
        public String selectSequence() {
            return SEQ;
        }

        @Override
        public List<ApplicationRow> selectApplications(long activityId) {
            return applications.stream().filter(a -> a.getActivityId() == activityId).toList();
        }

        @Override
        public ApplicationRow selectApplication(long activityId, long id) {
            return applications.stream()
                    .filter(a -> a.getActivityId() == activityId && a.getId() == id)
                    .findFirst().orElse(null);
        }

        @Override
        public int countApplications(long activityId) {
            return (int) applications.stream().filter(a -> a.getActivityId() == activityId).count();
        }

        @Override
        public int countApprovedApplications(long activityId) {
            return (int) applications.stream()
                    .filter(a -> a.getActivityId() == activityId && "approved".equals(a.getStatus()))
                    .count();
        }

        @Override
        public int countPendingApplications() {
            return (int) applications.stream().filter(a -> "pending".equals(a.getStatus())).count();
        }

        @Override
        public int insertApplication(ApplicationRow row) {
            if (duplicateOnInsert) {
                throw new DuplicateKeyException("uk_activity_shop");
            }
            row.setId((long) (applications.size() + 1));
            row.setStatus("pending");
            row.setShopName("单测店铺");
            row.setShopNo("S" + row.getShopId());
            row.setAppliedAt(LocalDateTime.now());
            applications.add(row);
            return 1;
        }

        @Override
        public int reviewApplication(long activityId, long id, String status, String reviewNote,
                                     LocalDateTime reviewedAt) {
            ApplicationRow row = selectApplication(activityId, id);
            if (row == null || !"pending".equals(row.getStatus())) {
                return 0;
            }
            row.setStatus(status);
            row.setReviewNote(reviewNote);
            row.setReviewedAt(reviewedAt);
            return 1;
        }

        @Override
        public int batchReview(long activityId, List<Long> ids, String status, String reviewNote,
                               LocalDateTime reviewedAt) {
            int n = 0;
            for (ApplicationRow row : applications) {
                if (row.getActivityId() == activityId && ids.contains(row.getId())
                        && "pending".equals(row.getStatus())) {
                    row.setStatus(status);
                    row.setReviewNote(reviewNote);
                    row.setReviewedAt(reviewedAt);
                    n++;
                }
            }
            return n;
        }

        @Override
        public ResultRow selectResult(long activityId) {
            return results.stream().filter(r -> r.getActivityId() == activityId).findFirst().orElse(null);
        }

        @Override
        public int upsertResult(ResultRow row) {
            upsertResultCalls++;
            results.removeIf(r -> r.getActivityId().equals(row.getActivityId()));
            row.setCollectedAt(LocalDateTime.now());
            results.add(row);
            return 1;
        }
    }
}
