package com.zhichi.zhichibackend.module.admin.service;

import com.zhichi.zhichibackend.common.api.PageResult;
import com.zhichi.zhichibackend.common.audit.AdminOperationLogger;
import com.zhichi.zhichibackend.common.auth.AccountStatusStore;
import com.zhichi.zhichibackend.common.auth.Identity;
import com.zhichi.zhichibackend.common.exception.BizException;
import com.zhichi.zhichibackend.common.exception.ErrorCode;
import com.zhichi.zhichibackend.module.admin.dto.AccountQuery;
import com.zhichi.zhichibackend.module.admin.dto.AccountStatusRequest;
import com.zhichi.zhichibackend.module.admin.mapper.AdminAccountMapper;
import com.zhichi.zhichibackend.module.admin.vo.AdminAccountDetailVO;
import com.zhichi.zhichibackend.module.admin.vo.AdminAccountVO;
import com.zhichi.zhichibackend.module.auth.mapper.AdminStepUpMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 用户管理（P3 · 用户管理）。
 *
 * <p><b>只做两件事</b>：看账号列表（含角色/店铺数）、禁用/启用账号。
 * 授予/撤销匠人身份不在这里——它归 {@code ArtisanRoleService}（{@code /auth/artisan/*}），
 * 两条能力分开，避免"改状态"顺手把角色也改了。
 *
 * <p><b>三条安全默认值</b>（都是"宁可拒绝也不制造无人可管的状态"，已登记待负责人确认）：
 * <ol>
 *   <li>不能禁用自己的账号：管理员把自己禁用后无法恢复（没有第二个入口）；</li>
 *   <li>不能禁用带 {@code admin} 角色的账号：当前库里只有 2 个管理员（A-05），
 *       禁掉一个就可能全站失去后台；</li>
 *   <li>不开放 {@code deleted}（注销）：不可逆，且与审计表外键纠缠。</li>
 * </ol>
 *
 * <p><b>生效路径</b>：禁用后立即 {@code revokeAllByUser(disabled)} 撤销该账号的 step-up 会话，
 * 并在事务提交后 {@code evict} 账号状态缓存；受保护请求在下一次校验时得到 {@code 401/40105}。
 * 这里不吊销 JWT（无状态、无黑名单，既有取舍），token 过期前仍会被状态检查挡住。
 */
@Service
public class AdminAccountService {

    private static final Logger log = LoggerFactory.getLogger(AdminAccountService.class);

    private static final String STATUS_ACTIVE = "active";
    private static final String STATUS_DISABLED = "disabled";
    private static final String STATUS_DELETED = "deleted";
    private static final String ROLE_ADMIN = "admin";

    private static final String ACTION_DISABLE = "user.disable";
    private static final String ACTION_ENABLE = "user.enable";
    private static final String TARGET_TYPE = "user_account";
    private static final String DISABLE_REASON = "disabled";

    private static final Set<String> ALL_STATUS = new LinkedHashSet<>(List.of(STATUS_ACTIVE, STATUS_DISABLED));
    private static final Set<String> ALL_ROLES = new LinkedHashSet<>(List.of("customer", "artisan", "admin"));

    private static final Map<String, String> STATUS_TEXT = Map.of(
            STATUS_ACTIVE, "正常",
            STATUS_DISABLED, "已禁用",
            STATUS_DELETED, "已注销");

    private final AdminAccountMapper mapper;
    private final AdminStepUpMapper stepUpMapper;
    private final AdminOperationLogger auditLogger;
    private final AccountStatusStore accountStatusStore;
    private final Identity identity;

    public AdminAccountService(AdminAccountMapper mapper,
                               AdminStepUpMapper stepUpMapper,
                               AdminOperationLogger auditLogger,
                               AccountStatusStore accountStatusStore,
                               Identity identity) {
        this.mapper = mapper;
        this.stepUpMapper = stepUpMapper;
        this.auditLogger = auditLogger;
        this.accountStatusStore = accountStatusStore;
        this.identity = identity;
    }

    /* ============================================================
     * 读
     * ============================================================ */

    /** 账号列表：角色 / 状态 / 关键词 / 测试号 四维筛选。 */
    public PageResult<AdminAccountVO> list(AccountQuery query) {
        AccountQuery q = query == null ? new AccountQuery() : query;
        if (q.getRole() != null && !ALL_ROLES.contains(q.getRole())) {
            throw BizException.invalidParam("不支持的角色筛选：" + q.getRole()
                    + "（可选 " + String.join("/", ALL_ROLES) + "）");
        }
        if (q.getStatus() != null && !ALL_STATUS.contains(q.getStatus())) {
            throw BizException.invalidParam("不支持的状态筛选：" + q.getStatus()
                    + "（可选 " + String.join("/", ALL_STATUS) + "；注销账号不进列表）");
        }

        long total = mapper.countAccounts(q.getRole(), q.getStatus(), q.getKeyword(), q.getIsTest());
        if (total == 0) {
            return PageResult.of(List.of(), 0, q.getPage(), q.getPageSize());
        }
        List<AdminAccountMapper.AccountRow> rows = mapper.selectAccounts(
                q.getRole(), q.getStatus(), q.getKeyword(), q.getIsTest(), q.offset(), q.getPageSize());
        List<AdminAccountVO> list = new ArrayList<>(rows.size());
        for (AdminAccountMapper.AccountRow row : rows) {
            list.add(toVO(row));
        }
        return PageResult.of(list, total, q.getPage(), q.getPageSize());
    }

    /**
     * 用户详情（列表之外的第二层）。
     *
     * <p>为什么现在补：任务要求用户管理支持"用户相关业务信息查询"，
     * 列表只给了 {@code shopCount}，无法判断"这个人是否有在跑的订单/售后"。
     * 详情补上店铺归属与四类计数，全部来自既有业务表，不做画像、不查 PII。
     */
    public AdminAccountDetailVO detail(long userId) {
        AdminAccountMapper.DetailRow row = mapper.selectDetail(userId);
        if (row == null) {
            throw BizException.notFound("账号");
        }

        AdminAccountDetailVO vo = new AdminAccountDetailVO();
        vo.setId(row.getId());
        vo.setUserNo(row.getUserNo());
        vo.setNickname(row.getNickname());
        vo.setStatus(row.getStatus());
        vo.setStatusText(STATUS_TEXT.getOrDefault(row.getStatus(), row.getStatus()));
        vo.setIsTest(row.getIsTest());
        vo.setLastLoginAt(row.getLastLoginAt());
        vo.setCreatedAt(row.getCreatedAt());
        vo.setRoles(parseRoles(row.getRolesCsv()));
        vo.setShopCount(nvl(row.getShopCount() == null ? null : row.getShopCount().longValue()));
        vo.setOrderCount(nvl(row.getOrderCount()));
        vo.setAftersaleCount(nvl(row.getAftersaleCount()));
        vo.setReviewCount(nvl(row.getReviewCount()));
        vo.setAddressCount(nvl(row.getAddressCount()));

        List<AdminAccountDetailVO.ShopVO> shops = new ArrayList<>();
        for (AdminAccountMapper.OwnerShopRow shop : mapper.selectOwnedShops(userId)) {
            AdminAccountDetailVO.ShopVO item = new AdminAccountDetailVO.ShopVO();
            item.setId(shop.getId());
            item.setShopNo(shop.getShopNo());
            item.setName(shop.getName());
            item.setStatus(shop.getStatus());
            item.setLevelCode(shop.getLevelCode());
            shops.add(item);
        }
        vo.setShops(shops);
        return vo;
    }

    private static long nvl(Long value) {
        return value == null ? 0L : value;
    }

    /* ============================================================
     * 禁用 / 启用
     * ============================================================ */
    /**
     * 账号状态变更（active ⇄ disabled）。
     *
     * @param userId 目标账号主键
     * @param req    {@code status} + {@code note}
     */
    @Transactional
    public AdminAccountVO changeStatus(long userId, AccountStatusRequest req) {
        AccountStatusRequest request = req == null ? new AccountStatusRequest(null, null) : req;
        String to = normalizeTarget(request.status());
        String note = request.note() == null ? "" : request.note().trim();
        if (note.length() > AccountStatusRequest.MAX_NOTE) {
            throw BizException.invalidParam("备注不能超过 " + AccountStatusRequest.MAX_NOTE + " 字");
        }

        AdminAccountMapper.AccountRow locked = mapper.selectAccountForUpdate(userId);
        if (locked == null || locked.getId() == null) {
            throw BizException.notFound("账号");
        }
        if (locked.getDeletedAt() != null) {
            throw new BizException(ErrorCode.CONFLICT, "账号已注销，不可再变更状态");
        }

        String from = locked.getStatus();
        if (to.equals(from)) {
            throw new BizException(ErrorCode.CONFLICT,
                    "账号当前已是[" + STATUS_TEXT.getOrDefault(to, to) + "]状态");
        }

        List<String> roles = parseRoles(locked.getRolesCsv());
        boolean targetIsAdmin = roles.contains(ROLE_ADMIN);

        if (STATUS_DISABLED.equals(to)) {
            // 自我保护：禁掉自己就再也进不来（没有第二个恢复入口）
            if (userId == identity.id()) {
                throw new BizException(ErrorCode.CONFLICT, "不能禁用自己的账号");
            }
            if (targetIsAdmin) {
                throw new BizException(ErrorCode.CONFLICT,
                        "不能禁用管理员账号（当前仅 2 个，禁掉可能全站失去后台），请人工处理");
            }
        }

        int rows = mapper.updateStatus(userId, from, to);
        if (rows == 0) {
            throw new BizException(ErrorCode.CONFLICT, "账号状态已变化，请刷新后重试");
        }

        Map<String, Object> before = new LinkedHashMap<>();
        before.put("status", from);
        Map<String, Object> after = new LinkedHashMap<>();
        after.put("status", to);
        if (!note.isEmpty()) {
            after.put("note", note);
        }
        auditLogger.logRequired(STATUS_DISABLED.equals(to) ? ACTION_DISABLE : ACTION_ENABLE,
                TARGET_TYPE, locked.getUserNo(), before, after);

        if (STATUS_DISABLED.equals(to)) {
            // 禁用后立刻失效已发的管理员提权会话（权限矩阵 §2.4：账号禁用是失效路径）
            stepUpMapper.revokeAllByUser(userId, DISABLE_REASON);
        }
        evictAfterCommit(userId);

        log.info("账号状态变更 adminId={} target={} userNo={} {} -> {}",
                identity.id(), userId, locked.getUserNo(), from, to);

        return toVO(mapper.selectAccount(userId));
    }

    /* ============================================================
     * 内部
     * ============================================================ */

    private String normalizeTarget(String status) {
        if (status == null) {
            throw BizException.invalidParam("status 不能为空（可选 active / disabled）");
        }
        if (STATUS_DELETED.equals(status)) {
            throw BizException.invalidParam(
                    "本轮不开放注销（deleted）：不可逆，且与审计外键约束冲突，属负责人决策项");
        }
        if (!ALL_STATUS.contains(status)) {
            throw BizException.invalidParam("status 只能是 active 或 disabled");
        }
        return status;
    }

    private AdminAccountVO toVO(AdminAccountMapper.AccountRow row) {
        AdminAccountVO vo = new AdminAccountVO();
        vo.setId(row.getId());
        vo.setUserNo(nullToEmpty(row.getUserNo()));
        vo.setNickname(nullToEmpty(row.getNickname()));
        vo.setStatus(row.getStatus());
        vo.setStatusText(STATUS_TEXT.getOrDefault(row.getStatus(), row.getStatus()));
        vo.setIsTest(row.getIsTest());
        vo.setRoles(parseRoles(row.getRolesCsv()));
        vo.setShopCount(row.getShopCount() == null ? 0 : row.getShopCount());
        vo.setLastLoginAt(row.getLastLoginAt());
        vo.setCreatedAt(row.getCreatedAt());
        return vo;
    }

    /** {@code GROUP_CONCAT} 结果 → 角色列表；缺角色返回空列表（不返回 null）。 */
    private static List<String> parseRoles(String csv) {
        if (csv == null || csv.isBlank()) {
            return List.of();
        }
        return Arrays.stream(csv.split(","))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .toList();
    }

    private static String nullToEmpty(String v) {
        return v == null ? "" : v;
    }

    private void evictAfterCommit(long userId) {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    accountStatusStore.evict(userId);
                }
            });
        } else {
            accountStatusStore.evict(userId);
        }
    }
}
