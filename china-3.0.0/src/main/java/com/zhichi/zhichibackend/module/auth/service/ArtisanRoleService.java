package com.zhichi.zhichibackend.module.auth.service;

import com.zhichi.zhichibackend.common.audit.AdminOperationLogger;
import com.zhichi.zhichibackend.common.auth.AccountStatusStore;
import com.zhichi.zhichibackend.common.auth.Identity;
import com.zhichi.zhichibackend.common.exception.BizException;
import com.zhichi.zhichibackend.common.exception.ErrorCode;
import com.zhichi.zhichibackend.module.auth.mapper.AdminStepUpMapper;
import com.zhichi.zhichibackend.module.auth.mapper.AuthUserMapper;
import com.zhichi.zhichibackend.module.auth.vo.ArtisanRoleVO;
import com.zhichi.zhichibackend.module.shop.mapper.ShopMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 匠人身份授予 / 撤销（P3 · 匠人审核，实现既有的 {@code POST /auth/artisan/grant|revoke}）。
 *
 * <p><b>与入驻审批的分工</b>：入驻审批（{@code ShopApplicationDecideService}）是"申请 → 建店 + 授角色"，
 * 一个事务里做完三件事；本类是<b>纯身份动作</b>——不建店、不改店铺、不碰申请单。
 * 用于两类场景：① 补授（审批绕过了角色授予的历史数据）；② 撤销（违规/退出）。
 *
 * <p><b>两条硬约束</b>
 * <ol>
 *   <li><b>撤销前必须没有在营店铺</b>：撤销 artisan 后该账号访问 {@code /merchant/**} 立刻 403，
 *       但店铺与作品仍在库里。若名下还有未软删店铺，直接 409 并提示先处理店铺——
 *       这是"安全默认值"（宁可让人先处理店铺，也不制造无人能管的店铺），
 *       真正的"撤销时店铺如何处置"属业务决策，登记待负责人确认。</li>
 *   <li><b>不允许把权限扩到 admin</b>：本类只处理 {@code artisan}，
 *       传入任何其它角色名的入口都不存在（方法签名就没有 role 参数）。</li>
 * </ol>
 *
 * <p><b>留痕与生效</b>：{@code artisan.grant}/{@code artisan.revoke} 均走 {@code logRequired}
 * （与入驻审批同一动作码，便于审计台按动作聚合）；撤销同时清账号状态缓存、撤销该账号的
 * step-up 会话（{@code role_revoked}）。<b>JWT 里的 rol 不会立刻变</b>——
 * 角色变更最长 2 小时生效是既有取舍（总控 R-08），本轮不改 token 机制。
 */
@Service
public class ArtisanRoleService {

    private static final Logger log = LoggerFactory.getLogger(ArtisanRoleService.class);

    private static final String ROLE_ARTISAN = "artisan";
    private static final String ACTION_GRANT = "artisan.grant";
    private static final String ACTION_REVOKE = "artisan.revoke";
    private static final String TARGET_TYPE = "user_role";
    private static final String STATUS_ACTIVE = "active";
    private static final String REVOKE_REASON_ROLE = "role_revoked";

    private final AuthUserMapper authUserMapper;
    private final ShopMapper shopMapper;
    private final AdminStepUpMapper stepUpMapper;
    private final AdminOperationLogger auditLogger;
    private final AccountStatusStore accountStatusStore;
    private final Identity identity;

    public ArtisanRoleService(AuthUserMapper authUserMapper,
                              ShopMapper shopMapper,
                              AdminStepUpMapper stepUpMapper,
                              AdminOperationLogger auditLogger,
                              AccountStatusStore accountStatusStore,
                              Identity identity) {
        this.authUserMapper = authUserMapper;
        this.shopMapper = shopMapper;
        this.stepUpMapper = stepUpMapper;
        this.auditLogger = auditLogger;
        this.accountStatusStore = accountStatusStore;
        this.identity = identity;
    }

    /**
     * 授予匠人身份（幂等）。
     *
     * @param userId 目标账号主键；为空时用 {@code userNo} 反查
     * @param userNo 对外编号（{@code U} 开头），仅在 {@code userId} 为空时使用
     */
    @Transactional
    public ArtisanRoleVO grant(Long userId, String userNo) {
        long targetId = resolveTarget(userId, userNo);
        AuthUserMapper.IdentityAccountRow account = requireUsableAccount(targetId);
        long adminId = identity.id();

        if (authUserMapper.selectRoles(targetId).contains(ROLE_ARTISAN)) {
            // 幂等：已是匠人，不重复写 user_role（uk_user_role 也没有第二行的意义）
            log.info("授予匠人 幂等命中 adminId={} target={}（已是 artisan）", adminId, targetId);
            return buildVO(account, false);
        }

        authUserMapper.insertRoleWithGrant(targetId, ROLE_ARTISAN, adminId);

        Map<String, Object> after = new LinkedHashMap<>();
        after.put("userId", targetId);
        after.put("role", ROLE_ARTISAN);
        after.put("grantedBy", adminId);
        auditLogger.logRequired(ACTION_GRANT, TARGET_TYPE, String.valueOf(targetId), null, after);

        // 角色写入后清缓存，让"账号可用性"判定立刻反映最新状态
        evictAfterCommit(targetId);

        log.info("授予匠人完成 adminId={} target={} userNo={}", adminId, targetId, account.getUserNo());
        return buildVO(account, true);
    }

    /**
     * 撤销匠人身份（幂等）。
     *
     * @throws BizException 404 账号不存在；409 名下仍有店铺；409 账号不可用
     */
    @Transactional
    public ArtisanRoleVO revoke(Long userId, String userNo) {
        long targetId = resolveTarget(userId, userNo);
        AuthUserMapper.IdentityAccountRow account = requireAccount(targetId);
        long adminId = identity.id();

        if (!authUserMapper.selectRoles(targetId).contains(ROLE_ARTISAN)) {
            log.info("撤销匠人 幂等命中 adminId={} target={}（本无 artisan）", adminId, targetId);
            return buildVO(account, false);
        }

        // 安全前置：名下还有未软删店铺时不允许撤销（否则店铺将无人可管）
        int owned = shopMapper.countOwnedShops(targetId);
        if (owned > 0) {
            throw new BizException(ErrorCode.CONFLICT,
                    "该账号名下仍有 " + owned + " 家店铺，请先关停或转交店铺后再撤销匠人身份");
        }

        authUserMapper.deleteRole(targetId, ROLE_ARTISAN);

        Map<String, Object> before = new LinkedHashMap<>();
        before.put("userId", targetId);
        before.put("role", ROLE_ARTISAN);
        Map<String, Object> after = new LinkedHashMap<>();
        after.put("userId", targetId);
        after.put("role", ROLE_ARTISAN);
        after.put("revokedBy", adminId);
        auditLogger.logRequired(ACTION_REVOKE, TARGET_TYPE, String.valueOf(targetId), before, after);

        // 撤销提权会话：角色没了，已发的 step-up 不应继续有效（权限矩阵 §2.4 失效路径）
        stepUpMapper.revokeAllByUser(targetId, REVOKE_REASON_ROLE);
        evictAfterCommit(targetId);

        log.info("撤销匠人完成 adminId={} target={} userNo={}", adminId, targetId, account.getUserNo());
        return buildVO(account, true);
    }

    /* ============================================================
     * 内部
     * ============================================================ */

    /** 定位目标账号：优先主键，其次对外编号；两者都缺 → 400。 */
    private long resolveTarget(Long userId, String userNo) {
        if (userId != null) {
            return userId;
        }
        if (userNo == null || userNo.isBlank()) {
            throw BizException.invalidParam("user_id 与 user_no 至少提供一个");
        }
        Long id = authUserMapper.selectIdByUserNo(userNo.trim());
        if (id == null) {
            throw BizException.notFound("账号");
        }
        return id;
    }

    private AuthUserMapper.IdentityAccountRow requireAccount(long userId) {
        AuthUserMapper.IdentityAccountRow row = authUserMapper.selectByUserId(userId);
        if (row == null || row.getUserId() == null) {
            throw BizException.notFound("账号");
        }
        return row;
    }

    /** 授予要求账号可用：禁用/注销的账号授了也用不了，属于无效操作。 */
    private AuthUserMapper.IdentityAccountRow requireUsableAccount(long userId) {
        AuthUserMapper.IdentityAccountRow row = requireAccount(userId);
        if (row.getDeletedAt() != null) {
            throw new BizException(ErrorCode.CONFLICT, "账号已注销，不能授予匠人身份");
        }
        if (!STATUS_ACTIVE.equals(row.getStatus())) {
            throw new BizException(ErrorCode.CONFLICT, "账号当前状态为 " + row.getStatus() + "，不能授予匠人身份");
        }
        return row;
    }

    private ArtisanRoleVO buildVO(AuthUserMapper.IdentityAccountRow account, boolean changed) {
        List<String> roles = authUserMapper.selectRoles(account.getUserId());
        ArtisanRoleVO vo = new ArtisanRoleVO();
        vo.setUserId(account.getUserId());
        vo.setUserNo(account.getUserNo() == null ? "" : account.getUserNo());
        vo.setNickname(account.getNickname() == null ? "" : account.getNickname());
        vo.setRoles(roles);
        vo.setArtisan(roles.contains(ROLE_ARTISAN));
        vo.setChanged(changed);
        return vo;
    }

    /** 事务提交后再清缓存，避免回滚后误清（与入驻审批同一处理）。 */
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
