package com.zhichi.zhichibackend.module.shopapplication.service;

import com.zhichi.zhichibackend.common.audit.AdminAuditMapper;
import com.zhichi.zhichibackend.common.audit.AdminOperationLogger;
import com.zhichi.zhichibackend.common.auth.Identity;
import com.zhichi.zhichibackend.common.exception.BizException;
import com.zhichi.zhichibackend.common.exception.ErrorCode;
import com.zhichi.zhichibackend.module.shopapplication.dto.ShopApplicationSubmitRequest;
import com.zhichi.zhichibackend.module.shopapplication.mapper.ShopApplicationMapper;
import com.zhichi.zhichibackend.module.shopapplication.mapper.ShopApplicationMapper.ShopApplicationRow;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@link ShopApplicationService} 单测（T0-3 起，T0-4 扩展）。
 *
 * <p>不加载 Spring、不连库：Mapper 用手写桩，加密用桩函数，审计用 {@code AdminOperationLogger}
 * 的桩 Mapper（不落库）。验证与正确性直接相关、后续任务会继续依赖的行为：
 * <ol>
 *   <li>已有 pending 时拒绝（T0-4 起为 409/40901），且<b>不落库</b>；</li>
 *   <li>必填缺失时在<b>加锁之前</b>拒绝；</li>
 *   <li>company 主体缺营业执照号 → 400/40001；</li>
 *   <li>撤回仅本人 + 仅 pending，越权按 404、非 pending 按 409。</li>
 * </ol>
 */
class ShopApplicationServiceTest {

    private static final long ME = 117L;

    private final StubMapper mapper = new StubMapper();
    private final StubIdentity identity = new StubIdentity();
    private final ApplyNoGenerator generator = new ApplyNoGenerator(mapper);
    private final AdminOperationLogger auditLogger =
            new AdminOperationLogger(new NoopAuditMapper(), identity);
    private final ShopApplicationService service =
            new ShopApplicationService(mapper, generator, identity, null, auditLogger,
                    phone -> new byte[]{1, 2, 3});

    @BeforeEach
    void reset() {
        mapper.reset();
    }

    @Test
    @DisplayName("① 已有 pending → 409/40901，且不插入")
    void duplicatePendingIsRejected() {
        mapper.pending = 1;

        BizException e = assertThrows(BizException.class, () -> service.submit(validRequest()));

        assertEquals(ErrorCode.CONFLICT, e.getErrorCode());
        assertTrue(e.getMessage().contains("已有待审核"), "message 应可读且指明原因");
        assertEquals(0, mapper.insertCalls, "重复 pending 不得落库");
        assertEquals(1, mapper.lockCalls, "应先锁用户行再判定");
    }

    @Test
    @DisplayName("② 缺 shop_name → 400/40001，且在加锁前拒绝")
    void missingShopNameIsRejectedBeforeLock() {
        ShopApplicationSubmitRequest request =
                new ShopApplicationSubmitRequest(null, "张三", "13800000004", null, null, null);

        BizException e = assertThrows(BizException.class, () -> service.submit(request));

        assertEquals(ErrorCode.INVALID_PARAM, e.getErrorCode());
        assertEquals(0, mapper.lockCalls, "非法请求不应占用行锁");
        assertEquals(0, mapper.insertCalls);
        assertNull(mapper.lastInserted, "不得产生任何写入");
    }

    @Test
    @DisplayName("③ company 缺营业执照号 → 400/40001")
    void companyRequiresLicenseNo() {
        ShopApplicationSubmitRequest request =
                new ShopApplicationSubmitRequest("企业店", "李四", "13800000004", "company", null, null);

        BizException e = assertThrows(BizException.class, () -> service.submit(request));

        assertEquals(ErrorCode.INVALID_PARAM, e.getErrorCode());
        assertTrue(e.getMessage().contains("营业执照号"), "message 应指明缺失字段");
    }

    @Test
    @DisplayName("④ 撤回非本人申请 → 404/40401（不泄露存在性）")
    void withdrawForeignApplicationIsNotFound() {
        ShopApplicationRow foreign = row("SQ-OTHER", 999L, "pending");
        mapper.byApplyNo.put("SQ-OTHER", foreign);

        BizException e = assertThrows(BizException.class, () -> service.withdraw("SQ-OTHER"));

        assertEquals(ErrorCode.NOT_FOUND, e.getErrorCode());
        assertEquals(0, mapper.withdrawCalls, "非本人不得触发撤回");
    }

    @Test
    @DisplayName("⑤ 撤回本人 pending → 成功置 withdrawn")
    void withdrawOwnPending() {
        ShopApplicationRow mine = row("SQ-MINE", ME, "pending");
        mapper.byApplyNo.put("SQ-MINE", mine);
        mapper.withdrawResult = 1;

        var vo = service.withdraw("SQ-MINE");

        assertEquals("withdrawn", vo.getStatus());
        assertEquals(1, mapper.withdrawCalls);
    }

    @Test
    @DisplayName("⑥ 撤回已审批申请 → 409/40901")
    void withdrawNonPendingIsConflict() {
        ShopApplicationRow mine = row("SQ-APPROVED", ME, "approved");
        mapper.byApplyNo.put("SQ-APPROVED", mine);

        BizException e = assertThrows(BizException.class, () -> service.withdraw("SQ-APPROVED"));

        assertEquals(ErrorCode.CONFLICT, e.getErrorCode());
        assertEquals(0, mapper.withdrawCalls, "非 pending 不应触发撤回");
    }

    private static ShopApplicationSubmitRequest validRequest() {
        return new ShopApplicationSubmitRequest("测试店铺", "张三", "13800000004", "personal", null, "简介");
    }

    private static ShopApplicationRow row(String applyNo, long userId, String status) {
        ShopApplicationRow r = new ShopApplicationRow();
        r.setApplyNo(applyNo);
        r.setApplicantUserId(userId);
        r.setShopName("测试店");
        r.setContactName("张三");
        r.setEntityType("personal");
        r.setStatus(status);
        r.setContactPhone(new byte[]{1, 2, 3});
        return r;
    }

    /* ---------------- 桩 ---------------- */

    private static class StubIdentity implements Identity {
        @Override
        public long id() {
            return ME;
        }

        @Override
        public String userNo() {
            return "T100001";
        }

        @Override
        public List<String> roles() {
            return List.of("customer");
        }

        @Override
        public boolean hasRole(String role) {
            return "customer".equalsIgnoreCase(role);
        }

        @Override
        public String jti() {
            return "jti-stub";
        }
    }

    /** 审计桩：不落库，只吞掉调用。 */
    private static class NoopAuditMapper implements AdminAuditMapper {
        @Override
        public int insert(AuditRow row) {
            return 1;
        }
    }

    private static class StubMapper implements ShopApplicationMapper {

        int pending = 0;
        int lockCalls = 0;
        int insertCalls = 0;
        int withdrawCalls = 0;
        int withdrawResult = 0;
        ShopApplicationRow lastInserted = null;
        final java.util.Map<String, ShopApplicationRow> byApplyNo = new java.util.HashMap<>();

        void reset() {
            pending = 0;
            lockCalls = 0;
            insertCalls = 0;
            withdrawCalls = 0;
            withdrawResult = 0;
            lastInserted = null;
            byApplyNo.clear();
        }

        @Override
        public Long lockUserRow(long userId) {
            lockCalls++;
            return userId;
        }

        @Override
        public int countPending(long userId) {
            return pending;
        }

        @Override
        public ShopApplicationRow selectByApplyNo(String applyNo) {
            return byApplyNo.get(applyNo);
        }

        @Override
        public ShopApplicationRow selectForUpdate(String applyNo) {
            return byApplyNo.get(applyNo);
        }

        @Override
        public int markDecided(String applyNo, String status, long reviewerUserId, String note) {
            return 1;
        }

        @Override
        public int withdraw(String applyNo, long userId) {
            withdrawCalls++;
            return withdrawResult;
        }

        @Override
        public int insert(ShopApplicationRow row) {
            insertCalls++;
            lastInserted = row;
            row.setId(1L);
            return 1;
        }

        @Override
        public List<ShopApplicationRow> selectMine(long userId) {
            return new ArrayList<>();
        }

        @Override
        public String selectSequence() {
            return "12345678901234567890";
        }

        /* P3 审核台只读队列：提交/撤回链路的单测不涉及，按"不该被调用"处理 */
        @Override
        public long countForAudit(String status, String keyword) {
            throw new UnsupportedOperationException();
        }

        @Override
        public List<com.zhichi.zhichibackend.module.shopapplication.mapper.ShopApplicationMapper.AdminApplicationRow>
                selectForAudit(String status, String keyword, int offset, int limit) {
            throw new UnsupportedOperationException();
        }
    }
}
