package com.zhichi.zhichibackend.module.admin.service;

import com.zhichi.zhichibackend.common.audit.AdminOperationLogger;
import com.zhichi.zhichibackend.common.auth.AccountStatusStore;
import com.zhichi.zhichibackend.common.auth.Identity;
import com.zhichi.zhichibackend.common.exception.BizException;
import com.zhichi.zhichibackend.common.exception.ErrorCode;
import com.zhichi.zhichibackend.module.admin.dto.ShopApplicationDecideRequest;
import com.zhichi.zhichibackend.module.admin.vo.ShopApplicationDecideVO;
import com.zhichi.zhichibackend.module.auth.mapper.AuthUserMapper;
import com.zhichi.zhichibackend.module.shop.mapper.ShopMapper;
import com.zhichi.zhichibackend.module.shop.mapper.ShopMemberMapper;
import com.zhichi.zhichibackend.module.shopapplication.mapper.ShopApplicationMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 入驻审批 + 身份授予/撤销（T0-5）。
 *
 * <p>审批事务（总控计划 §4.8 / V4 §13.3）：
 * <ol>
 *   <li>锁申请行（{@code SELECT ... FOR UPDATE}，防并发重复审批 → D-06）；</li>
 *   <li>通过 → 建店（先临时号插入拿 id，再同事务回填正式号）；</li>
 *   <li>插 owner（{@code shop_member}）；</li>
 *   <li>授 artisan 角色（{@code user_role}，带 {@code granted_by}）；</li>
 *   <li>标记申请 decided；</li>
 *   <li>{@code logRequired}（关键审计，失败即整体回滚）；</li>
 *   <li>{@code afterCommit} 里 {@code evict}（避免回滚后误清缓存）。</li>
 * </ol>
 *
 * <p>三处数据一致（G6）：{@code shop}(active) / {@code shop_member}(owner) / {@code user_role}(artisan)。
 *
 * <p>禁止事项：顾客可调 grant；无 {@code granted_by} 的授权；本任务用 {@code logBestEffort}。
 */
@Service
public class ShopApplicationDecideService {

    private static final Logger log = LoggerFactory.getLogger(ShopApplicationDecideService.class);

    private static final String ROLE_ARTISAN = "artisan";
    private static final String STATUS_APPROVED = "approved";
    private static final String STATUS_REJECTED = "rejected";
    private static final String STATUS_ACTIVE = "active";

    /** 临时号随机字符集。 */
    private static final char[] RANDOM_CHARS = "ABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789".toCharArray();
    private static final SecureRandom RANDOM = new SecureRandom();

    private final ShopApplicationMapper applicationMapper;
    private final ShopMapper shopMapper;
    private final ShopMemberMapper shopMemberMapper;
    private final AuthUserMapper authUserMapper;
    private final AdminOperationLogger auditLogger;
    private final AccountStatusStore accountStatusStore;
    private final Identity identity;

    public ShopApplicationDecideService(ShopApplicationMapper applicationMapper,
                                        ShopMapper shopMapper,
                                        ShopMemberMapper shopMemberMapper,
                                        AuthUserMapper authUserMapper,
                                        AdminOperationLogger auditLogger,
                                        AccountStatusStore accountStatusStore,
                                        Identity identity) {
        this.applicationMapper = applicationMapper;
        this.shopMapper = shopMapper;
        this.shopMemberMapper = shopMemberMapper;
        this.authUserMapper = authUserMapper;
        this.auditLogger = auditLogger;
        this.accountStatusStore = accountStatusStore;
        this.identity = identity;
    }

    /**
     * 审批决策（通过 / 驳回）。
     *
     * @param applyNo 申请编号（路径参数）
     */
    @Transactional
    public ShopApplicationDecideVO decide(String applyNo, ShopApplicationDecideRequest request) {
        if (applyNo == null || applyNo.isBlank()) {
            throw BizException.invalidParam("申请编号不能为空");
        }
        ShopApplicationDecideRequest req = request == null
                ? ShopApplicationDecideRequest.from(null) : request;

        // 决策合法性：只能是 approved / rejected
        if (!req.isApprove() && !req.isReject()) {
            throw BizException.invalidParam("decision 只能是 approved 或 rejected");
        }
        // reject 必须给 note（G6：reject 无 note → 400）
        if (req.isReject() && (req.note() == null || req.note().isBlank())) {
            throw BizException.invalidParam("驳回必须填写审批意见");
        }

        long adminId = identity.id();

        // 1) 锁申请行（串行化并发审批）
        ShopApplicationMapper.ShopApplicationRow app = applicationMapper.selectForUpdate(applyNo.trim());
        if (app == null) {
            throw BizException.notFound("入驻申请");
        }
        if (!"pending".equals(app.getStatus())) {
            throw BizException.invalidParam("该申请已处理");
        }

        long applicantId = app.getApplicantUserId();
        String beforeStatus = app.getStatus();
        // review_note 是 NOT NULL DEFAULT ''，approve 时 note 可为空，落库前统一转空串
        String note = req.note() == null ? "" : req.note();

        Map<String, Object> before = new LinkedHashMap<>();
        before.put("applyNo", app.getApplyNo());
        before.put("status", beforeStatus);
        Map<String, Object> after = new LinkedHashMap<>();
        after.put("applyNo", app.getApplyNo());

        if (req.isApprove()) {
            // 2) 建店（临时号 → 回填正式号）
            long shopId = createShop(app);
            // 3) 插 owner
            shopMemberMapper.insertOwner(shopId, applicantId);
            // 4) 授 artisan 角色（幂等：已存在则跳过）
            grantArtisan(applicantId, adminId);
            // 5) 标记 decided
            int marked = applicationMapper.markDecided(app.getApplyNo(), STATUS_APPROVED, adminId, note);
            if (marked == 0) {
                throw new BizException(ErrorCode.CONFLICT, "该申请已被并发处理");
            }
            after.put("status", STATUS_APPROVED);
            after.put("shopId", shopId);
        } else {
            // 驳回：只更新申请状态，不建店、不授角色
            int marked = applicationMapper.markDecided(app.getApplyNo(), STATUS_REJECTED, adminId, note);
            if (marked == 0) {
                throw new BizException(ErrorCode.CONFLICT, "该申请已被并发处理");
            }
            after.put("status", STATUS_REJECTED);
        }

        // 6) 关键审计：同事务，失败即整体回滚（绝不"业务成功但无审计"）
        auditLogger.logRequired("application.decide", "shop_application", app.getApplyNo(), before, after);

        // 7) 事务提交后 evict（避免回滚后误清缓存）；无事务环境（纯单测）跳过
        final long evictUserId = applicantId;
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    accountStatusStore.evict(evictUserId);
                }
            });
        } else {
            accountStatusStore.evict(evictUserId);
        }

        log.info("入驻审批完成 applyNo={} decision={} applicant={} admin={}",
                app.getApplyNo(), after.get("status"), applicantId, adminId);

        return buildVO(app.getApplyNo(), (String) after.get("status"), note);
    }

    /**
     * 授予 artisan（幂等）。已有 artisan 角色时跳过插入（grant 幂等，G6）。
     *
     * <p>同时写一条 {@code artisan.grant} 关键审计。
     */
    private void grantArtisan(long userId, long adminId) {
        if (authUserMapper.selectRoles(userId).contains(ROLE_ARTISAN)) {
            return; // 幂等：已授予则跳过
        }
        authUserMapper.insertRoleWithGrant(userId, ROLE_ARTISAN, adminId);
        Map<String, Object> after = new LinkedHashMap<>();
        after.put("userId", userId);
        after.put("role", ROLE_ARTISAN);
        after.put("grantedBy", adminId);
        auditLogger.logRequired("artisan.grant", "user_role", String.valueOf(userId), null, after);
    }

    /** 建店：先临时号插入拿 id，再同事务回填正式号（§13.4，M09 已核对）。 */
    private long createShop(ShopApplicationMapper.ShopApplicationRow app) {
        ShopMapper.ShopInsertRow row = new ShopMapper.ShopInsertRow();
        row.setShopNo("S-TMP-" + shortRandom(12));
        row.setName(app.getShopName());
        row.setEntityType(app.getEntityType());
        row.setIntro(app.getIntro());
        row.setOwnerUserId(app.getApplicantUserId());
        row.setStatus(STATUS_ACTIVE);
        row.setIsTest(false);
        row.setLevelCode("cert");
        row.setCity("");
        shopMapper.insertWithNo(row);

        long id = row.getId();
        String shopNo = "S" + String.format("%06d", id);
        shopMapper.updateShopNo(id, shopNo);
        return id;
    }

    /** 12 位随机 [A-Z0-9]，临时号 S-TMP- + 12 = 18 字符 ≤32。 */
    private static String shortRandom(int len) {
        StringBuilder sb = new StringBuilder(len);
        for (int i = 0; i < len; i++) {
            sb.append(RANDOM_CHARS[RANDOM.nextInt(RANDOM_CHARS.length)]);
        }
        return sb.toString();
    }

    private ShopApplicationDecideVO buildVO(String applyNo, String status, String note) {
        ShopApplicationDecideVO vo = new ShopApplicationDecideVO();
        vo.setApplyNo(applyNo);
        vo.setStatus(status);
        vo.setDecidedAt(LocalDateTime.now());
        vo.setReviewNote(note == null ? "" : note);
        return vo;
    }
}
