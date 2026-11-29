package com.zhichi.zhichibackend.module.coupon.service;

import com.zhichi.zhichibackend.common.audit.AdminOperationLogger;
import com.zhichi.zhichibackend.common.exception.BizException;
import com.zhichi.zhichibackend.common.exception.ErrorCode;
import com.zhichi.zhichibackend.module.coupon.dto.CouponTemplateInput;
import com.zhichi.zhichibackend.module.coupon.mapper.CouponMapper;
import com.zhichi.zhichibackend.module.coupon.vo.CouponClaimVO;
import com.zhichi.zhichibackend.module.coupon.vo.CouponTemplateVO;
import com.zhichi.zhichibackend.module.coupon.vo.UserCouponVO;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;

/**
 * 优惠券模板管理 + 领取（W6-3）。
 *
 * <p><b>权限边界</b>：四个模板写操作的路由级门禁是 ADMIN + step-up（见
 * {@code SecurityPaths.ADMIN_AREA} 与 {@code WebConfig.STEP_UP_WRITE_ONLY_PATTERNS}），
 * 服务层不再重复判角色——重复判定会让"两处口径不一致"成为可能。
 * <b>领取</b>只要求登录态，归属天然是本人（{@code user_coupon.user_id} 取自已验签身份）。
 *
 * <p><b>三条不可让步的规则</b>：
 * <ol>
 *   <li>已发放（{@code claimed_count > 0}）后<b>锁定关键字段</b>：券类型、门槛、减免、封顶、
 *       发行总量都不能再改——已发出去的券承诺的是旧条件，改了就是"事后改约"；</li>
 *   <li>删除仅限"一张都没发出去"的模板；否则 409（历史券会指向不存在的模板）；</li>
 *   <li>领券不超发：行锁 + 条件 UPDATE（{@link CouponMapper#incrementClaimed}）双保险。</li>
 * </ol>
 *
 * <p><b>审计</b>：四个模板写操作都走 {@code logRequired}（同事务，写失败即回滚）。
 * 领取属 C 端动作，不写 {@code admin_operation_log}（D-05 的用户操作日志表尚未建，
 * P-05 未授权），只落业务日志。
 */
@Service
public class CouponService {

    private static final Logger log = LoggerFactory.getLogger(CouponService.class);

    private static final String ACTION_CREATE = "coupon.template.create";
    private static final String ACTION_UPDATE = "coupon.template.update";
    private static final String ACTION_TOGGLE = "coupon.template.toggle";
    private static final String ACTION_DELETE = "coupon.template.delete";

    private static final DateTimeFormatter NO_STAMP = DateTimeFormatter.ofPattern("yyyyMMddHHmmss");
    private static final int CODE_RETRY = 5;

    private final CouponMapper mapper;
    private final AdminOperationLogger audit;

    public CouponService(CouponMapper mapper, AdminOperationLogger audit) {
        this.mapper = mapper;
        this.audit = audit;
    }

    /* ============================================================
     * 1. 模板写
     * ============================================================ */

    @Transactional
    public CouponTemplateVO create(long adminUserId, Map<String, Object> body) {
        CouponTemplateInput in = CouponTemplateInput.from(body);
        in.validateForCreate();

        CouponMapper.TemplateRow row = new CouponMapper.TemplateRow();
        row.setCouponCode(nextCode());
        row.setName(in.getName());
        row.setCouponType(in.getCouponType());
        row.setThresholdAmount(in.getThresholdAmount());
        row.setDiscountValue(in.getDiscountValue());
        row.setDiscountUnit(in.getDiscountUnit());
        row.setMaxDiscountAmount(in.getMaxDiscountAmount());
        row.setTotalQuantity(in.getTotalQuantity());
        row.setPerUserLimit(in.getPerUserLimit());
        row.setNote(in.getNote() == null ? "" : in.getNote());
        row.setStartsAt(in.getStartsAt());
        row.setEndsAt(in.getEndsAt());
        row.setEnabled(true);
        row.setCreatedBy(adminUserId);

        mapper.insertTemplate(row);
        if (in.isScopesPresent() && in.getScopes() != null) {
            for (CouponTemplateInput.Scope scope : in.getScopes()) {
                mapper.insertScope(row.getId(), scope.scopeType(), scope.scopeRefId());
            }
        }

        audit.logRequired(ACTION_CREATE, "coupon_template", row.getCouponCode(),
                null, snapshot(row));
        log.info("券模板创建 id={} code={} type={} by={}",
                row.getId(), row.getCouponCode(), row.getCouponType(), adminUserId);
        return requireVO(row.getId());
    }

    @Transactional
    public CouponTemplateVO update(long templateId, Map<String, Object> body) {
        CouponMapper.TemplateRow current = mapper.selectTemplateForUpdate(templateId);
        if (current == null) {
            throw BizException.notFound("券模板");
        }
        CouponTemplateInput in = CouponTemplateInput.from(body);
        in.validatePresentFields();

        boolean claimed = current.getClaimedCount() != null && current.getClaimedCount() > 0;
        if (claimed) {
            rejectLockedFields(in);
        }

        // 合并"未传保持原值"，再在完整快照上校验类型自洽
        CouponMapper.TemplateRow merged = new CouponMapper.TemplateRow();
        merged.setId(current.getId());
        merged.setCouponType(in.isCouponTypePresent() ? in.getCouponType() : current.getCouponType());
        merged.setName(in.isNamePresent() ? in.getName() : current.getName());
        merged.setThresholdAmount(in.isThresholdAmountPresent()
                ? in.getThresholdAmount() : current.getThresholdAmount());
        merged.setDiscountValue(in.isDiscountValuePresent()
                ? in.getDiscountValue() : current.getDiscountValue());
        merged.setDiscountUnit(in.isDiscountUnitPresent()
                ? in.getDiscountUnit() : current.getDiscountUnit());
        merged.setMaxDiscountAmount(in.isMaxDiscountAmountPresent()
                ? in.getMaxDiscountAmount() : current.getMaxDiscountAmount());
        merged.setTotalQuantity(in.isTotalQuantityPresent()
                ? in.getTotalQuantity() : current.getTotalQuantity());
        merged.setPerUserLimit(in.isPerUserLimitPresent()
                ? in.getPerUserLimit() : current.getPerUserLimit());
        merged.setNote(in.isNotePresent() ? in.getNote() : current.getNote());
        merged.setStartsAt(in.isStartsAtPresent() ? in.getStartsAt() : current.getStartsAt());
        merged.setEndsAt(in.isEndsAtPresent() ? in.getEndsAt() : current.getEndsAt());

        CouponTemplateInput check = CouponTemplateInput.forValidation(
                merged.getCouponType(), merged.getThresholdAmount(),
                merged.getDiscountValue(), merged.getMaxDiscountAmount());
        check.validateTypeConsistency();
        in.validateWindow(merged.getStartsAt(), merged.getEndsAt(), false);
        merged.setDiscountUnit(check.getDiscountUnit());
        merged.setThresholdAmount(check.getThresholdAmount());
        merged.setMaxDiscountAmount(check.getMaxDiscountAmount());

        mapper.updateTemplate(merged);
        if (in.isScopesPresent() && in.getScopes() != null) {
            mapper.deleteScopes(current.getId());
            for (CouponTemplateInput.Scope scope : in.getScopes()) {
                mapper.insertScope(current.getId(), scope.scopeType(), scope.scopeRefId());
            }
        }

        audit.logRequired(ACTION_UPDATE, "coupon_template", current.getCouponCode(),
                snapshot(current), snapshot(merged));
        log.info("券模板更新 id={} claimed={} by={}", templateId, current.getClaimedCount(), "admin");
        return requireVO(templateId);
    }

    @Transactional
    public CouponTemplateVO toggle(long templateId, Map<String, Object> body) {
        if (body == null || !(body.get("enabled") instanceof Boolean enabled)) {
            throw BizException.invalidParam("缺少 enabled（布尔值）");
        }
        CouponMapper.TemplateRow current = mapper.selectTemplateForUpdate(templateId);
        if (current == null) {
            throw BizException.notFound("券模板");
        }
        if (Boolean.TRUE.equals(current.getEnabled()) == enabled) {
            // 幂等：状态未变不重复写库，也不重复记审计（避免刷出无意义的审计行）
            return requireVO(templateId);
        }
        mapper.updateEnabled(templateId, enabled);
        Map<String, Object> before = new LinkedHashMap<>();
        before.put("enabled", Boolean.TRUE.equals(current.getEnabled()));
        Map<String, Object> after = new LinkedHashMap<>();
        after.put("enabled", enabled);
        audit.logRequired(ACTION_TOGGLE, "coupon_template", current.getCouponCode(), before, after);
        log.info("券模板上下架 id={} enabled={}", templateId, enabled);
        return requireVO(templateId);
    }

    @Transactional
    public void delete(long templateId) {
        CouponMapper.TemplateRow current = mapper.selectTemplateForUpdate(templateId);
        if (current == null) {
            throw BizException.notFound("券模板");
        }
        if (current.getClaimedCount() != null && current.getClaimedCount() > 0) {
            throw new BizException(ErrorCode.CONFLICT,
                    "该券已发放 " + current.getClaimedCount() + " 张，不能删除；请改为下架");
        }
        mapper.deleteScopes(templateId);
        mapper.deleteTemplate(templateId);
        audit.logRequired(ACTION_DELETE, "coupon_template", current.getCouponCode(),
                snapshot(current), null);
        log.info("券模板删除 id={} code={}", templateId, current.getCouponCode());
    }

    /* ============================================================
     * 2. 领取
     * ============================================================ */

    @Transactional
    public CouponClaimVO claim(long userId, String rawTemplateId) {
        long templateId;
        try {
            templateId = Long.parseLong(rawTemplateId);
        } catch (NumberFormatException e) {
            throw BizException.notFound("券模板");
        }

        CouponMapper.TemplateRow template = mapper.selectTemplateForUpdate(templateId);
        if (template == null) {
            throw BizException.notFound("券模板");
        }
        if (!Boolean.TRUE.equals(template.getEnabled())) {
            throw new BizException(ErrorCode.CONFLICT, "该券已下架");
        }
        LocalDateTime now = LocalDateTime.now();
        if (template.getStartsAt() != null && now.isBefore(template.getStartsAt())) {
            throw new BizException(ErrorCode.CONFLICT, "该券尚未开始发放");
        }
        if (template.getEndsAt() != null && now.isAfter(template.getEndsAt())) {
            throw new BizException(ErrorCode.CONFLICT, "该券已过有效期");
        }
        int limit = template.getPerUserLimit() == null ? 1 : template.getPerUserLimit();
        if (mapper.countUserCoupons(userId, templateId) >= limit) {
            throw new BizException(ErrorCode.CONFLICT, "已达到单人限领 " + limit + " 张");
        }
        if (mapper.incrementClaimed(templateId) == 0) {
            throw new BizException(ErrorCode.CONFLICT, "该券已领完");
        }

        CouponMapper.UserCouponRow coupon = new CouponMapper.UserCouponRow();
        coupon.setCouponNo(nextCouponNo());
        coupon.setUserId(userId);
        coupon.setCouponTemplateId(templateId);
        coupon.setStatus("unused");
        coupon.setExpiresAt(template.getEndsAt());
        mapper.insertUserCoupon(coupon);

        Long id = mapper.selectUserCouponIdByNo(coupon.getCouponNo());
        CouponMapper.UserCouponRow saved = id == null ? null : mapper.selectUserCoupon(id);
        if (saved == null) {
            throw new BizException(ErrorCode.INTERNAL_ERROR);
        }
        log.info("领券成功 userId={} templateId={} couponNo={}", userId, templateId, saved.getCouponNo());

        CouponClaimVO vo = new CouponClaimVO();
        vo.setId(String.valueOf(saved.getId()));
        vo.setCouponNo(saved.getCouponNo());
        vo.setTemplateId(String.valueOf(saved.getCouponTemplateId()));
        vo.setStatus(saved.getStatus());
        vo.setClaimedAt(saved.getClaimedAt());
        vo.setExpiresAt(saved.getExpiresAt());
        return vo;
    }

    /* ============================================================
     * 3. 内部
     * ============================================================ */

    /** 已发放后仍允许修改的字段：只有名称、说明与结束时间（延后）。 */
    private static void rejectLockedFields(CouponTemplateInput in) {
        List<String> locked = new ArrayList<>();
        if (in.isCouponTypePresent()) {
            locked.add("couponType");
        }
        if (in.isThresholdAmountPresent()) {
            locked.add("thresholdAmount");
        }
        if (in.isDiscountValuePresent()) {
            locked.add("discountValue");
        }
        if (in.isDiscountUnitPresent()) {
            locked.add("discountUnit");
        }
        if (in.isMaxDiscountAmountPresent()) {
            locked.add("maxDiscountAmount");
        }
        if (in.isTotalQuantityPresent()) {
            locked.add("totalQuantity");
        }
        if (in.isPerUserLimitPresent()) {
            locked.add("perUserLimit");
        }
        if (!locked.isEmpty()) {
            throw new BizException(ErrorCode.CONFLICT,
                    "该券已发放，以下字段不可再修改：" + String.join("、", locked)
                            + "；可改名称、说明与结束时间");
        }
    }

    /* ============================================================
     * 2. 读（P0-1）
     * ============================================================ */

    /**
     * 券模板列表。
     *
     * <p><b>管理员与顾客看到的不是同一批</b>：管理员要管停用/过期的模板，
     * 顾客只能看到"现在真的能领"的。这条差异放在服务层，Controller 只传身份。
     *
     * @param userId 顾客视角的当前用户；管理员传 null
     * @param admin  管理员看全量
     */
    public List<CouponTemplateVO> templates(Long userId, boolean admin, String type, Boolean enabledOnly) {
        List<CouponMapper.TemplateRow> rows = mapper.selectTemplates(userId, !admin);
        if (rows.isEmpty()) {
            return List.of();
        }
        List<Long> ids = new ArrayList<>(rows.size());
        for (CouponMapper.TemplateRow row : rows) {
            ids.add(row.getId());
        }
        Map<Long, List<CouponMapper.ScopeRow>> scopes = new LinkedHashMap<>();
        for (CouponMapper.ScopeRow scope : mapper.selectScopesByTemplateIds(ids)) {
            scopes.computeIfAbsent(scope.getTemplateId(), k -> new ArrayList<>()).add(scope);
        }
        List<CouponTemplateVO> list = new ArrayList<>(rows.size());
        for (CouponMapper.TemplateRow row : rows) {
            // 可选筛选：type / enabled（前端既有参数，保持语义但由服务端执行）
            if (type != null && !type.trim().isEmpty()
                    && !type.trim().equals(row.getCouponType())) {
                continue;
            }
            if (Boolean.TRUE.equals(enabledOnly) && !Boolean.TRUE.equals(row.getEnabled())) {
                continue;
            }
            list.add(toTemplateVO(row, scopes.getOrDefault(row.getId(), List.of())));
        }
        return list;
    }

    /**
     * 券模板详情。
     *
     * <p>顾客视角下"不可领"的模板一律 404：停用/过期/发完/已领满都按不存在处理，
     * 避免通过详情接口绕过列表的可见性规则。
     */
    public CouponTemplateVO template(long templateId, Long userId, boolean admin) {
        CouponMapper.TemplateRow row = mapper.selectTemplate(templateId);
        if (row == null) {
            throw BizException.notFound("券模板");
        }
        if (!admin && !isClaimable(row, userId)) {
            throw BizException.notFound("券模板");
        }
        return toTemplateVO(row, mapper.selectScopes(templateId));
    }

    /**
     * 我的优惠券。
     *
     * @param status unused / used / expired；空 = 全部
     */
    public List<UserCouponVO> mine(long userId, String status) {
        String filter = normalizeStatusFilter(status);
        LocalDateTime now = LocalDateTime.now();
        List<UserCouponVO> result = new ArrayList<>();
        for (CouponMapper.UserCouponDetailRow row : mapper.selectUserCoupons(userId)) {
            String derived = deriveStatus(row, now);
            if (filter != null && !filter.equals(derived)) {
                continue;
            }
            UserCouponVO vo = new UserCouponVO();
            vo.setId(String.valueOf(row.getId()));
            vo.setCouponNo(row.getCouponNo());
            vo.setTemplateId(String.valueOf(row.getCouponTemplateId()));
            vo.setStatus(derived);
            vo.setClaimedAt(row.getClaimedAt());
            vo.setUsedAt(row.getUsedAt());
            vo.setExpiresAt(row.getExpiresAt());

            UserCouponVO.TemplateBrief t = new UserCouponVO.TemplateBrief();
            t.setId(String.valueOf(row.getCouponTemplateId()));
            t.setName(row.getTemplateName());
            t.setCouponType(row.getCouponType());
            t.setThresholdAmount(row.getThresholdAmount());
            t.setDiscountValue(row.getDiscountValue());
            t.setDiscountUnit(row.getDiscountUnit());
            t.setMaxDiscountAmount(row.getMaxDiscountAmount());
            t.setNote(row.getNote() == null ? "" : row.getNote());
            t.setStartsAt(row.getStartsAt());
            t.setEndsAt(row.getEndsAt());
            t.setEnabled(row.getEnabled());
            vo.setTemplate(t);
            result.add(vo);
        }
        return result;
    }

    /** 过滤参数只接受三个状态；空 = 全部；其他值 400。 */
    private static String normalizeStatusFilter(String status) {
        if (status == null || status.trim().isEmpty()) {
            return null;
        }
        String t = status.trim();
        if (!"unused".equals(t) && !"used".equals(t) && !"expired".equals(t)) {
            throw BizException.invalidParam("不支持的券状态：" + t);
        }
        return t;
    }

    /**
     * 状态推导：已核销 → used；未核销但已过期 → expired；其余 unused。
     * 库里的 {@code status='expired'} 也照常认，避免定时任务与推导结果打架。
     */
    private static String deriveStatus(CouponMapper.UserCouponDetailRow row, LocalDateTime now) {
        if ("used".equals(row.getStatus())) {
            return "used";
        }
        if ("expired".equals(row.getStatus())) {
            return "expired";
        }
        if (row.getExpiresAt() != null && now.isAfter(row.getExpiresAt())) {
            return "expired";
        }
        return "unused";
    }

    /** 顾客可见性：启用 + 在有效期内 + 未发完 + 未超单人限领。 */
    private boolean isClaimable(CouponMapper.TemplateRow row, Long userId) {
        if (!Boolean.TRUE.equals(row.getEnabled())) {
            return false;
        }
        LocalDateTime now = LocalDateTime.now();
        if (row.getStartsAt() != null && now.isBefore(row.getStartsAt())) {
            return false;
        }
        if (row.getEndsAt() != null && now.isAfter(row.getEndsAt())) {
            return false;
        }
        int total = row.getTotalQuantity() == null ? 0 : row.getTotalQuantity();
        int claimed = row.getClaimedCount() == null ? 0 : row.getClaimedCount();
        if (total > 0 && claimed >= total) {
            return false;
        }
        if (userId != null) {
            int limit = row.getPerUserLimit() == null ? 1 : row.getPerUserLimit();
            if (mapper.countUserCoupons(userId, row.getId()) >= limit) {
                return false;
            }
        }
        return true;
    }

    private CouponTemplateVO requireVO(long templateId) {
        CouponMapper.TemplateRow row = mapper.selectTemplate(templateId);
        if (row == null) {
            throw BizException.notFound("券模板");
        }
        return toTemplateVO(row, mapper.selectScopes(templateId));
    }

    private CouponTemplateVO toTemplateVO(CouponMapper.TemplateRow row,
                                          List<CouponMapper.ScopeRow> scopeRows) {
        CouponTemplateVO vo = new CouponTemplateVO();
        vo.setId(String.valueOf(row.getId()));
        vo.setCouponCode(row.getCouponCode());
        vo.setName(row.getName());
        vo.setCouponType(row.getCouponType());
        vo.setThresholdAmount(row.getThresholdAmount());
        vo.setDiscountValue(row.getDiscountValue());
        vo.setDiscountUnit(row.getDiscountUnit());
        vo.setMaxDiscountAmount(row.getMaxDiscountAmount());
        vo.setTotalQuantity(row.getTotalQuantity());
        vo.setPerUserLimit(row.getPerUserLimit());
        vo.setClaimedCount(row.getClaimedCount());
        vo.setUsedCount(row.getUsedCount());
        vo.setNote(row.getNote() == null ? "" : row.getNote());
        vo.setStartsAt(row.getStartsAt());
        vo.setEndsAt(row.getEndsAt());
        vo.setEnabled(row.getEnabled());
        vo.setCreatedAt(row.getCreatedAt());
        vo.setUpdatedAt(row.getUpdatedAt());

        List<CouponTemplateVO.ScopeVO> scopes = new ArrayList<>();
        for (CouponMapper.ScopeRow scope : scopeRows) {
            CouponTemplateVO.ScopeVO s = new CouponTemplateVO.ScopeVO();
            s.setScopeType(scope.getScopeType());
            s.setScopeRefId(String.valueOf(scope.getScopeRefId()));
            s.setScopeCode(scope.getScopeCode());
            s.setScopeName(scope.getScopeName());
            scopes.add(s);
        }
        vo.setScopes(scopes);
        return vo;
    }

    private static Map<String, Object> snapshot(CouponMapper.TemplateRow row) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("couponCode", row.getCouponCode());
        map.put("name", row.getName());
        map.put("couponType", row.getCouponType());
        map.put("thresholdAmount", row.getThresholdAmount());
        map.put("discountValue", row.getDiscountValue());
        map.put("discountUnit", row.getDiscountUnit());
        map.put("maxDiscountAmount", row.getMaxDiscountAmount());
        map.put("totalQuantity", row.getTotalQuantity());
        map.put("perUserLimit", row.getPerUserLimit());
        map.put("note", row.getNote());
        map.put("startsAt", row.getStartsAt());
        map.put("endsAt", row.getEndsAt());
        map.put("enabled", row.getEnabled());
        return map;
    }

    /**
     * 券模板编号：{@code CP} + 秒级时间戳 + 3 位随机。
     *
     * <p>只做"唯一键冲突重试"，不做"先查再插"——{@code uk_coupon_code} 才是唯一仲裁者；
     * 重试次数有限（5 次），失败即 500（不静默生成重复编号）。
     */
    private String nextCode() {
        for (int i = 0; i < CODE_RETRY; i++) {
            String code = "CP" + LocalDateTime.now().format(NO_STAMP)
                    + String.format("%03d", ThreadLocalRandom.current().nextInt(1000));
            if (mapper.selectIdByCode(code) == null) {
                return code;
            }
        }
        throw new BizException(ErrorCode.INTERNAL_ERROR);
    }

    /** 券实例编号：{@code UC} + 秒级时间戳 + 4 位随机（{@code uk_coupon_no} 兜底）。 */
    private String nextCouponNo() {
        for (int i = 0; i < CODE_RETRY; i++) {
            String no = "UC" + LocalDateTime.now().format(NO_STAMP)
                    + String.format("%04d", ThreadLocalRandom.current().nextInt(10000));
            if (mapper.selectUserCouponIdByNo(no) == null) {
                return no;
            }
        }
        throw new BizException(ErrorCode.INTERNAL_ERROR);
    }

}
