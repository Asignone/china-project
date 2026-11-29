package com.zhichi.zhichibackend.module.admin.service;

import com.zhichi.zhichibackend.common.audit.AdminAuditMapper;
import com.zhichi.zhichibackend.common.audit.AdminOperationLogger;
import com.zhichi.zhichibackend.common.auth.AccountStatusStore;
import com.zhichi.zhichibackend.common.auth.Identity;
import com.zhichi.zhichibackend.common.exception.BizException;
import com.zhichi.zhichibackend.common.exception.ErrorCode;
import com.zhichi.zhichibackend.config.AuthProperties;
import com.zhichi.zhichibackend.module.admin.dto.ShopApplicationDecideRequest;
import com.zhichi.zhichibackend.module.auth.mapper.AuthUserMapper;
import com.zhichi.zhichibackend.module.shop.mapper.ShopMapper;
import com.zhichi.zhichibackend.module.shop.mapper.ShopMemberMapper;
import com.zhichi.zhichibackend.module.shopapplication.mapper.ShopApplicationMapper;
import com.zhichi.zhichibackend.module.shopapplication.mapper.ShopApplicationMapper.ShopApplicationRow;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@link ShopApplicationDecideService} 单测（T0-5，纯 JUnit，不加载 Spring、不连库）。
 *
 * <p>桩掉所有 Mapper + 审计 + 缓存，验证五类正确性（V4 §13.6 单测列）：
 * 重复审批、非 pending、reject 无 note、grant 幂等、shop_no 格式。
 * 注意：{@code @Transactional} 的 afterCommit 在纯单测（无 Spring）下不会触发，
 * 故 evict 的即时性由接口测试验证；本类聚焦业务判定。
 */
class ShopApplicationDecideServiceTest {

    private static final long ADMIN = 118L;
    private static final long APPLICANT = 117L;

    private StubApplicationMapper applicationMapper;
    private StubShopMapper shopMapper;
    private StubMemberMapper memberMapper;
    private StubAuthMapper authMapper;
    private AdminOperationLogger auditLogger;
    private ShopApplicationDecideService service;

    @BeforeEach
    void setUp() {
        applicationMapper = new StubApplicationMapper();
        shopMapper = new StubShopMapper();
        memberMapper = new StubMemberMapper();
        authMapper = new StubAuthMapper();
        auditLogger = new AdminOperationLogger(new NoopAuditMapper(), stubIdentity());
        // 构造真实 store（无参 AuthProperties 有默认 ttl），纯单测下 afterCommit 不触发，evict 不被调用
        AccountStatusStore store = new AccountStatusStore(null, new AuthProperties());
        service = new ShopApplicationDecideService(
                applicationMapper, shopMapper, memberMapper, authMapper, auditLogger, store, stubIdentity());
    }

    @Test
    void approve_createsShopAndGrantsRole_withShopNoFormat() {
        applicationMapper.row = pendingRow("SQ-1");
        shopMapper.nextId = 20L;

        service.decide("SQ-1", ShopApplicationDecideRequest.from(
                java.util.Map.of("decision", "approved")));

        assertEquals(1, shopMapper.insertCalls, "应建店");
        assertEquals(1, memberMapper.insertOwnerCalls, "应插 owner");
        assertEquals(1, authMapper.insertGrantCalls, "应授 artisan");
        assertEquals("S000020", shopMapper.finalShopNo, "正式号应为 S+6 位");
        assertTrue(shopMapper.finalShopNo.matches("^S\\d{6}$"), "shop_no 格式 S+6 位数字");
        assertEquals("approved", applicationMapper.markedStatus);
        assertEquals(ADMIN, applicationMapper.markedReviewer);
    }

    @Test
    void reject_requiresNote() {
        applicationMapper.row = pendingRow("SQ-2");

        BizException e = assertThrows(BizException.class, () ->
                service.decide("SQ-2", ShopApplicationDecideRequest.from(
                        java.util.Map.of("decision", "rejected"))));

        assertEquals(ErrorCode.INVALID_PARAM, e.getErrorCode());
        assertEquals(0, shopMapper.insertCalls, "驳回不应建店");
        assertEquals(0, authMapper.insertGrantCalls, "驳回不应授角色");
    }

    @Test
    void reject_withNote_marksRejected_noShopCreated() {
        applicationMapper.row = pendingRow("SQ-3");

        var vo = service.decide("SQ-3", ShopApplicationDecideRequest.from(
                java.util.Map.of("decision", "rejected", "note", "资质不符")));

        assertEquals("rejected", vo.getStatus());
        assertEquals("rejected", applicationMapper.markedStatus);
        assertEquals(0, shopMapper.insertCalls);
        assertEquals(0, memberMapper.insertOwnerCalls);
    }

    @Test
    void nonPending_isRejected() {
        applicationMapper.row = pendingRow("SQ-4");
        applicationMapper.row.setStatus("approved");

        BizException e = assertThrows(BizException.class, () ->
                service.decide("SQ-4", ShopApplicationDecideRequest.from(
                        java.util.Map.of("decision", "approved"))));

        assertEquals(ErrorCode.INVALID_PARAM, e.getErrorCode());
        assertTrue(e.getMessage().contains("已处理"));
    }

    @Test
    void grant_isIdempotent_whenRoleAlreadyExists() {
        applicationMapper.row = pendingRow("SQ-5");
        authMapper.existingRoles = new ArrayList<>(List.of("customer", "artisan"));

        service.decide("SQ-5", ShopApplicationDecideRequest.from(
                java.util.Map.of("decision", "approved")));

        assertEquals(0, authMapper.insertGrantCalls, "已有 artisan 角色时不应重复插入");
        assertEquals(1, shopMapper.insertCalls, "建店仍应执行");
    }

    @Test
    void duplicateDecision_isBlockedByStatusPredicate() {
        // markDecided 返回 0 = 状态谓词未命中（已被并发决策）
        applicationMapper.row = pendingRow("SQ-6");
        applicationMapper.markDecidedResult = 0;

        BizException e = assertThrows(BizException.class, () ->
                service.decide("SQ-6", ShopApplicationDecideRequest.from(
                        java.util.Map.of("decision", "approved"))));

        assertEquals(ErrorCode.CONFLICT, e.getErrorCode());
    }

    @Test
    void auditFailure_propagatesAndRollsBack() {
        // 审计写失败必须传播（AuditWriteException），业务不落库（G6：审计失败 → 事务回滚）
        applicationMapper.row = pendingRow("SQ-7");
        AdminOperationLogger failingLogger = new AdminOperationLogger(
                new NoopAuditMapper() {
                    @Override
                    public int insert(AuditRow row) {
                        throw new IllegalStateException("stub: audit down");
                    }
                }, stubIdentity());
        ShopApplicationDecideService failingService = new ShopApplicationDecideService(
                applicationMapper, shopMapper, memberMapper, authMapper, failingLogger,
                new AccountStatusStore(null, new AuthProperties()), stubIdentity());

        assertThrows(RuntimeException.class, () ->
                failingService.decide("SQ-7", ShopApplicationDecideRequest.from(
                        java.util.Map.of("decision", "approved"))));

        // 审计抛错 → 后续逻辑（evict 之前）已抛出，建店/授角色虽执行但事务回滚由 @Transactional 保证
        // 纯单测无事务，这里断言"审计异常确实向上传播"，回滚行为由接口/集成验证覆盖
        assertEquals(1, shopMapper.insertCalls, "建店已执行（真实回滚由 @Transactional 保证）");
    }

    /* ---------------- 桩 ---------------- */

    private static Identity stubIdentity() {
        return new Identity() {
            @Override
            public long id() { return ADMIN; }

            @Override
            public String userNo() { return "T100003"; }

            @Override
            public List<String> roles() { return List.of("admin", "customer"); }

            @Override
            public boolean hasRole(String role) { return "admin".equalsIgnoreCase(role); }

            @Override
            public String jti() { return "jti"; }
        };
    }

    private static ShopApplicationRow pendingRow(String applyNo) {
        ShopApplicationRow r = new ShopApplicationRow();
        r.setId(1L);
        r.setApplyNo(applyNo);
        r.setApplicantUserId(APPLICANT);
        r.setEntityType("personal");
        r.setShopName("测试店");
        r.setContactName("张三");
        r.setStatus("pending");
        return r;
    }

    private static class NoopAuditMapper implements AdminAuditMapper {
        @Override
        public int insert(AuditRow row) { return 1; }
    }

    private static class StubApplicationMapper implements ShopApplicationMapper {
        ShopApplicationRow row;
        String markedStatus;
        long markedReviewer;
        int markDecidedResult = 1;

        @Override public Long lockUserRow(long userId) { return userId; }
        @Override public int countPending(long userId) { return 0; }
        @Override public ShopApplicationRow selectByApplyNo(String applyNo) { return row; }
        @Override public ShopApplicationRow selectForUpdate(String applyNo) { return row; }
        @Override public int markDecided(String applyNo, String status, long reviewerUserId, String note) {
            markedStatus = status;
            markedReviewer = reviewerUserId;
            return markDecidedResult;
        }
        @Override public int withdraw(String applyNo, long userId) { return 0; }
        @Override public int insert(ShopApplicationRow r) { return 1; }
        @Override public List<ShopApplicationRow> selectMine(long userId) { return List.of(); }
        @Override public String selectSequence() { return "1"; }
        @Override public long countForAudit(String status, String keyword) { return 0; }
        @Override public List<com.zhichi.zhichibackend.module.shopapplication.mapper.ShopApplicationMapper.AdminApplicationRow> selectForAudit(String status, String keyword, int offset, int limit) { return List.of(); }
    }

    private static class StubShopMapper implements ShopMapper {
        long nextId = 20L;
        int insertCalls = 0;
        String finalShopNo;

        @Override public int insertWithNo(ShopInsertRow row) {
            insertCalls++;
            row.setId(nextId);
            return 1;
        }
        @Override public int updateShopNo(long id, String shopNo) {
            finalShopNo = shopNo;
            return 1;
        }
        @Override public List<ShopRow> selectList(String artisan) { return List.of(); }
        @Override public ShopRow selectByNo(String shopNo) { return null; }
        @Override public ShopRow selectById(Long id) { return null; }
        @Override public List<MediaRow> selectMedia(List<Long> shopIds) { return List.of(); }
        @Override public MyShopRow selectByIdForMember(long shopId, long userId) { return null; }
        @Override public List<MyShopRow> selectMyShops(long userId) { return List.of(); }
        @Override public int countOwnedShops(long userId) { return 0; }
    }

    private static class StubMemberMapper implements ShopMemberMapper {
        int insertOwnerCalls = 0;

        @Override public int insertOwner(long shopId, long userId) {
            insertOwnerCalls++;
            return 1;
        }
        @Override public List<Long> selectShopIdsByUserId(long userId) { return List.of(); }
        @Override public MemberRow selectMembership(long shopId, long userId) { return null; }
        @Override public Long selectProductShopId(long productId) { return null; }
    }

    private static class StubAuthMapper implements AuthUserMapper {
        int insertGrantCalls = 0;
        List<String> existingRoles = new ArrayList<>(List.of("customer"));

        @Override public List<String> selectRoles(long userId) { return existingRoles; }
        @Override public int insertRoleWithGrant(long userId, String roleCode, long grantedBy) {
            insertGrantCalls++;
            return 1;
        }
        @Override public int insertRole(long userId, String roleCode) { return 1; }
        @Override public int deleteRole(long userId, String roleCode) { return 1; }
        @Override public IdentityAccountRow selectByPhoneHash(String hash) { return null; }
        @Override public IdentityAccountRow selectByUserId(long userId) { return null; }
        @Override public Long selectIdByUserNo(String userNo) { return null; }
        @Override public ShopRow selectShopByOwner(long userId) { return null; }
        @Override public ProfileRow selectProfile(long userId) { return null; }
        @Override public int insertAccount(AccountInsert row) { return 1; }
        @Override public int insertIdentity(long userId, String provider, String hash, byte[] encrypted) { return 1; }
        @Override public int insertProfile(long userId) { return 1; }
        @Override public int insertPrivacySetting(long userId) { return 1; }
        @Override public int updateLastLogin(long userId) { return 1; }
    }
}
