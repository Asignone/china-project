package com.zhichi.zhichibackend.module.admin.service;

import com.zhichi.zhichibackend.common.audit.AdminAuditMapper;
import com.zhichi.zhichibackend.common.audit.AdminOperationLogger;
import com.zhichi.zhichibackend.common.auth.AccountStatusStore;
import com.zhichi.zhichibackend.common.auth.Identity;
import com.zhichi.zhichibackend.common.exception.BizException;
import com.zhichi.zhichibackend.common.exception.ErrorCode;
import com.zhichi.zhichibackend.config.AuthProperties;
import com.zhichi.zhichibackend.module.admin.dto.AccountQuery;
import com.zhichi.zhichibackend.module.admin.dto.AccountStatusRequest;
import com.zhichi.zhichibackend.module.admin.mapper.AdminAccountMapper;
import com.zhichi.zhichibackend.module.admin.vo.AdminAccountVO;
import com.zhichi.zhichibackend.module.auth.mapper.AdminStepUpMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * {@link AdminAccountService} 单测（P3 · 用户管理 / L2）。
 *
 * <p>重点不是"能改状态"，而是五条不能破的边界：
 * <ol>
 *   <li><b>不自锁</b>：管理员不能禁用自己；</li>
 *   <li><b>不断档</b>：不能禁用带 admin 角色的账号（全库仅 2 个管理员）；</li>
 *   <li><b>不越界</b>：注销（deleted）不开放，传了显式 400；</li>
 *   <li><b>有留痕</b>：禁/启用分别写 {@code user.disable}/{@code user.enable}（logRequired）；</li>
 *   <li><b>即时失效</b>：禁用时撤销该账号 step-up 会话（reason=disabled）。</li>
 * </ol>
 */
class AdminAccountServiceTest {

    private static final long ADMIN_ID = 119L;
    private static final long TARGET_ID = 117L;

    private static final Identity ADMIN = new Identity() {
        @Override
        public long id() {
            return ADMIN_ID;
        }

        @Override
        public String userNo() {
            return "T100003";
        }

        @Override
        public List<String> roles() {
            return List.of("admin");
        }

        @Override
        public boolean hasRole(String role) {
            return "admin".equals(role);
        }

        @Override
        public String jti() {
            return "admin-jti";
        }
    };

    private StubAccountMapper mapper;
    private StubStepUpMapper stepUpMapper;
    private StubAuditMapper auditMapper;
    private AdminAccountService service;

    @BeforeEach
    void setUp() {
        mapper = new StubAccountMapper();
        stepUpMapper = new StubStepUpMapper();
        auditMapper = new StubAuditMapper();
        service = new AdminAccountService(
                mapper,
                stepUpMapper,
                new AdminOperationLogger(auditMapper, ADMIN),
                new AccountStatusStore(null, new AuthProperties()),
                ADMIN);
    }

    /* ============================================================
     * 列表
     * ============================================================ */

    @Test
    @DisplayName("列表：非法角色 / 非法状态均 400 且不查库")
    void listRejectsIllegalFilters() {
        AccountQuery badRole = new AccountQuery();
        badRole.setRole("owner");
        BizException e1 = assertThrows(BizException.class, () -> service.list(badRole));
        assertThat(e1.getErrorCode()).isEqualTo(ErrorCode.INVALID_PARAM);

        AccountQuery badStatus = new AccountQuery();
        badStatus.setStatus("deleted");
        BizException e2 = assertThrows(BizException.class, () -> service.list(badStatus));
        assertThat(e2.getErrorCode()).isEqualTo(ErrorCode.INVALID_PARAM);

        assertThat(mapper.countCalls).isZero();
    }

    @Test
    @DisplayName("列表：空集不执行分页查询")
    void listEmptySkipsPageQuery() {
        mapper.total = 0;

        var page = service.list(new AccountQuery());

        assertThat(page.getTotal()).isZero();
        assertThat(mapper.selectCalls).isZero();
    }

    @Test
    @DisplayName("列表：角色串解析 + 店铺数 + 状态文案")
    void listMapsRolesAndShopCount() {
        mapper.total = 1;
        AdminAccountMapper.AccountRow row = account("active", null);
        row.setRolesCsv("admin,artisan,customer");
        row.setShopCount(2);
        mapper.rows = List.of(row);

        AdminAccountVO vo = service.list(new AccountQuery()).getList().get(0);

        assertThat(vo.getRoles()).containsExactly("admin", "artisan", "customer");
        assertThat(vo.getShopCount()).isEqualTo(2);
        assertThat(vo.getStatusText()).isEqualTo("正常");
        assertThat(vo.getUserNo()).isEqualTo("U100005");
    }

    @Test
    @DisplayName("列表：无角色时返回空列表而不是 null")
    void listHandlesNullRolesCsv() {
        mapper.total = 1;
        AdminAccountMapper.AccountRow row = account("active", null);
        row.setRolesCsv(null);
        mapper.rows = List.of(row);

        AdminAccountVO vo = service.list(new AccountQuery()).getList().get(0);

        assertThat(vo.getRoles()).isEmpty();
        assertThat(vo.getShopCount()).isZero();
    }

    /* ============================================================
     * 禁用 / 启用
     * ============================================================ */

    @Test
    @DisplayName("禁用：写 user.disable 审计 + 撤销 step-up 会话（reason=disabled）")
    void disableWritesAuditAndRevokesStepUp() {
        mapper.row = account("active", null);
        mapper.row.setRolesCsv("customer");

        AdminAccountVO vo = service.changeStatus(TARGET_ID, new AccountStatusRequest("disabled", "恶意刷单"));

        assertThat(vo.getStatus()).isEqualTo("disabled");
        assertThat(mapper.lastFrom).isEqualTo("active");
        assertThat(mapper.lastTo).isEqualTo("disabled");
        assertThat(auditMapper.rows.get(0).getAction()).isEqualTo("user.disable");
        assertThat(auditMapper.rows.get(0).getTargetType()).isEqualTo("user_account");
        assertThat(auditMapper.rows.get(0).getTargetId()).isEqualTo("U100005");
        assertThat(auditMapper.rows.get(0).getAfterJson()).contains("恶意刷单");
        assertThat(stepUpMapper.revokeAllCalls).isEqualTo(1);
        assertThat(stepUpMapper.lastReason).isEqualTo("disabled");
    }

    @Test
    @DisplayName("启用：写 user.enable 审计，不动 step-up（本就无有效会话）")
    void enableWritesAuditWithoutStepUpRevoke() {
        mapper.row = account("disabled", null);
        mapper.row.setRolesCsv("customer");

        service.changeStatus(TARGET_ID, new AccountStatusRequest("active", null));

        assertThat(auditMapper.rows.get(0).getAction()).isEqualTo("user.enable");
        assertThat(stepUpMapper.revokeAllCalls).isZero();
    }

    @Test
    @DisplayName("不能禁用自己：409，不写库不留痕")
    void cannotDisableSelf() {
        mapper.row = account("active", null);
        mapper.row.setId(ADMIN_ID);
        mapper.row.setRolesCsv("admin,customer");

        BizException e = assertThrows(BizException.class,
                () -> service.changeStatus(ADMIN_ID, new AccountStatusRequest("disabled", null)));

        assertThat(e.getErrorCode()).isEqualTo(ErrorCode.CONFLICT);
        assertThat(mapper.updateCalls).isZero();
        assertThat(auditMapper.rows).isEmpty();
    }

    @Test
    @DisplayName("不能禁用管理员账号：409（全库 2 个 admin，禁掉可能全站失去后台）")
    void cannotDisableOtherAdmin() {
        mapper.row = account("active", null);
        mapper.row.setRolesCsv("admin,artisan");

        BizException e = assertThrows(BizException.class,
                () -> service.changeStatus(TARGET_ID, new AccountStatusRequest("disabled", null)));

        assertThat(e.getErrorCode()).isEqualTo(ErrorCode.CONFLICT);
        assertThat(e.getMessage()).contains("管理员");
        assertThat(mapper.updateCalls).isZero();
    }

    @Test
    @DisplayName("重复禁用：409")
    void disableAlreadyDisabledConflict() {
        mapper.row = account("disabled", null);
        mapper.row.setRolesCsv("customer");

        BizException e = assertThrows(BizException.class,
                () -> service.changeStatus(TARGET_ID, new AccountStatusRequest("disabled", null)));

        assertThat(e.getErrorCode()).isEqualTo(ErrorCode.CONFLICT);
        assertThat(mapper.updateCalls).isZero();
    }

    @Test
    @DisplayName("注销：status=deleted → 400，不落库")
    void deletedTargetStatusRejected() {
        mapper.row = account("active", null);

        BizException e = assertThrows(BizException.class,
                () -> service.changeStatus(TARGET_ID, new AccountStatusRequest("deleted", null)));

        assertThat(e.getErrorCode()).isEqualTo(ErrorCode.INVALID_PARAM);
        assertThat(e.getMessage()).contains("注销");
        assertThat(mapper.updateCalls).isZero();
    }

    @Test
    @DisplayName("已注销账号：409，不可再变更")
    void softDeletedAccountConflict() {
        mapper.row = account("active", LocalDateTime.now());

        BizException e = assertThrows(BizException.class,
                () -> service.changeStatus(TARGET_ID, new AccountStatusRequest("disabled", null)));

        assertThat(e.getErrorCode()).isEqualTo(ErrorCode.CONFLICT);
        assertThat(mapper.updateCalls).isZero();
    }

    @Test
    @DisplayName("并发：源状态谓词影响 0 行 → 409，不留痕")
    void concurrentConflict() {
        mapper.row = account("active", null);
        mapper.row.setRolesCsv("customer");
        mapper.updateRows = 0;

        BizException e = assertThrows(BizException.class,
                () -> service.changeStatus(TARGET_ID, new AccountStatusRequest("disabled", null)));

        assertThat(e.getErrorCode()).isEqualTo(ErrorCode.CONFLICT);
        assertThat(auditMapper.rows).isEmpty();
        assertThat(stepUpMapper.revokeAllCalls).isZero();
    }

    @Test
    @DisplayName("账号不存在：404")
    void accountNotFound() {
        mapper.row = null;

        BizException e = assertThrows(BizException.class,
                () -> service.changeStatus(999L, new AccountStatusRequest("disabled", null)));

        assertThat(e.getErrorCode()).isEqualTo(ErrorCode.NOT_FOUND);
    }

    /* ============================================================ */

    private static AdminAccountMapper.AccountRow account(String status, LocalDateTime deletedAt) {
        AdminAccountMapper.AccountRow row = new AdminAccountMapper.AccountRow();
        row.setId(TARGET_ID);
        row.setUserNo("U100005");
        row.setNickname("匠人甲");
        row.setStatus(status);
        row.setIsTest(false);
        row.setDeletedAt(deletedAt);
        row.setCreatedAt(LocalDateTime.now().minusDays(3));
        return row;
    }

    private static class StubAccountMapper implements AdminAccountMapper {

        long total;
        List<AccountRow> rows = new ArrayList<>();
        AccountRow row;
        int updateRows = 1;
        DetailRow detail;
        List<OwnerShopRow> ownedShops = new ArrayList<>();

        int countCalls;
        int selectCalls;
        int updateCalls;
        String lastFrom;
        String lastTo;

        @Override
        public long countAccounts(String role, String status, String keyword, Boolean isTest) {
            countCalls++;
            return total;
        }

        @Override
        public List<AccountRow> selectAccounts(String role, String status, String keyword,
                                               Boolean isTest, int offset, int limit) {
            selectCalls++;
            return rows;
        }

        @Override
        public AccountRow selectAccount(long userId) {
            return row;
        }

        @Override
        public AccountRow selectAccountForUpdate(long userId) {
            return row;
        }

        // W7 用户详情补口：桩只保证"方法存在且默认返回空"，详情断言另建用例时再扩展
        @Override
        public DetailRow selectDetail(long userId) {
            return detail;
        }

        @Override
        public List<OwnerShopRow> selectOwnedShops(long userId) {
            return ownedShops;
        }

        @Override
        public int updateStatus(long userId, String from, String to) {
            updateCalls++;
            lastFrom = from;
            lastTo = to;
            if (updateRows > 0 && row != null) {
                row.setStatus(to);
            }
            return updateRows;
        }
    }

    private static class StubStepUpMapper implements AdminStepUpMapper {

        int revokeAllCalls;
        String lastReason;

        @Override
        public int revokeAllByUser(long userId, String reason) {
            revokeAllCalls++;
            lastReason = reason;
            return 1;
        }

        @Override
        public int insert(AdminStepUpRow row) {
            throw new UnsupportedOperationException();
        }

        @Override
        public AdminStepUpRow selectValid(long userId, String jti) {
            throw new UnsupportedOperationException();
        }

        @Override
        public int revokeByUserAndJti(long userId, String jti, String reason) {
            throw new UnsupportedOperationException();
        }
    }

    private static class StubAuditMapper implements AdminAuditMapper {
        final List<AuditRow> rows = new ArrayList<>();

        @Override
        public int insert(AuditRow row) {
            rows.add(row);
            return 1;
        }
    }
}
