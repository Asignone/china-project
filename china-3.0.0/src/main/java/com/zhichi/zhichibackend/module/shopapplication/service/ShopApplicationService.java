package com.zhichi.zhichibackend.module.shopapplication.service;

import com.zhichi.zhichibackend.common.audit.AdminOperationLogger;
import com.zhichi.zhichibackend.common.auth.Identity;
import com.zhichi.zhichibackend.common.exception.BizException;
import com.zhichi.zhichibackend.common.exception.ErrorCode;
import com.zhichi.zhichibackend.common.security.PhoneCipher;
import com.zhichi.zhichibackend.common.security.PhoneNormalizer;
import com.zhichi.zhichibackend.module.shopapplication.dto.ShopApplicationSubmitRequest;
import com.zhichi.zhichibackend.module.shopapplication.mapper.ShopApplicationMapper;
import com.zhichi.zhichibackend.module.shopapplication.vo.ShopApplicationVO;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/**
 * 入驻申请服务（T0-3 最小闭环）。
 *
 * <p><b>这是提交入口的唯一实现</b>：T0-4 只在此扩展（补长度/主体类型/撤回/40901/审计），
 * <b>不得</b>另建 {@code submitV2} / {@code submitWithLock} 之类旁路方法。
 *
 * <p>并发方案（施工单 §12.3）：锁 {@code user_account} 主键行 → 查 pending → 插入。
 * 同一用户被串行化，不同用户互不影响；<b>不用</b>唯一索引（终态多单共存无法用唯一键表达）。
 *
 * <p>字段校验顺序：先校验（不产生副作用、不持锁）→ 再加锁查重 → 再加密 → 再插入。
 * 这样非法请求不会占用行锁，也不会额外消耗一次加密。
 */
@Service
public class ShopApplicationService {

    private static final Logger log = LoggerFactory.getLogger(ShopApplicationService.class);

    private static final String STATUS_PENDING = "pending";
    private static final String STATUS_WITHDRAWN = "withdrawn";
    private static final int MAX_SHOP_NAME = 64;
    private static final int MAX_CONTACT_NAME = 32;
    private static final int MAX_LICENSE_NO = 64;

    private final ShopApplicationMapper mapper;
    private final ApplyNoGenerator applyNoGenerator;
    private final Identity identity;
    private final PhoneCipher phoneCipher;
    private final AdminOperationLogger auditLogger;
    /** 加密入口单独持有，便于单测注入桩而不必构造真实密钥（生产恒为 {@code phoneCipher::encrypt}）。 */
    private final Function<String, byte[]> encryptor;

    @Autowired
    public ShopApplicationService(ShopApplicationMapper mapper,
                                  ApplyNoGenerator applyNoGenerator,
                                  Identity identity,
                                  PhoneCipher phoneCipher,
                                  AdminOperationLogger auditLogger) {
        this(mapper, applyNoGenerator, identity, phoneCipher, auditLogger, phoneCipher::encrypt);
    }

    /** 测试专用：不加载 Spring，也不构造真实加解密密钥。 */
    ShopApplicationService(ShopApplicationMapper mapper,
                           ApplyNoGenerator applyNoGenerator,
                           Identity identity,
                           PhoneCipher phoneCipher,
                           AdminOperationLogger auditLogger,
                           Function<String, byte[]> encryptor) {
        this.mapper = mapper;
        this.applyNoGenerator = applyNoGenerator;
        this.identity = identity;
        this.phoneCipher = phoneCipher;
        this.auditLogger = auditLogger;
        this.encryptor = encryptor;
    }

    /**
     * 提交入驻申请。
     *
     * <p>重复 pending 返回 <b>409/40901</b>（T0-4 由 400/40001 升级，见施工单 §10.4a）。
     * 提交审计走 {@code logBestEffort}（§5.6，D-7 已决：非权限动作）。
     */
    @Transactional
    public ShopApplicationVO submit(ShopApplicationSubmitRequest request) {
        Validated validated = validate(request);

        long userId = identity.id();
        // 1) 锁用户行：同一用户的并发提交在此串行
        Long locked = mapper.lockUserRow(userId);
        if (locked == null) {
            // token 合法但账号不存在（被物理删除等异常），按未认证处理
            throw new BizException(ErrorCode.UNAUTHORIZED);
        }
        // 2) 查 pending：此时不可能被并发插入
        if (mapper.countPending(userId) > 0) {
            throw new BizException(ErrorCode.CONFLICT, "已有待审核的入驻申请，请勿重复提交");
        }

        // 3) 加密手机号：失败必须 fail-closed（绝不留空存明文）
        byte[] cipherText;
        try {
            cipherText = encryptor.apply(validated.phone());
        } catch (RuntimeException e) {
            log.error("入驻申请手机号加密失败 userId={}", userId, e);
            throw new BizException(ErrorCode.INTERNAL_ERROR, "提交失败，请稍后重试");
        }
        if (cipherText == null || cipherText.length == 0) {
            log.error("入驻申请手机号加密结果为空 userId={}", userId);
            throw new BizException(ErrorCode.INTERNAL_ERROR, "提交失败，请稍后重试");
        }

        // 4) 插入
        ShopApplicationMapper.ShopApplicationRow row = new ShopApplicationMapper.ShopApplicationRow();
        row.setApplyNo(applyNoGenerator.next());
        row.setApplicantUserId(userId);
        row.setEntityType(validated.entityType());
        row.setShopName(validated.shopName());
        row.setContactName(validated.contactName());
        row.setContactPhone(cipherText);
        // 表定义是 NOT NULL DEFAULT ''：NULL 会触发 1048，这里按"空串=未填写"落库
        row.setLicenseNo(validated.licenseNo() == null ? "" : validated.licenseNo());
        row.setIntro(validated.intro());
        row.setStatus(STATUS_PENDING);
        mapper.insert(row);

        log.info("入驻申请已提交 userId={} applyNo={} entityType={}", userId, row.getApplyNo(), row.getEntityType());

        // 5) 审计（best-effort，非权限动作；失败不影响提交）
        Map<String, Object> after = new LinkedHashMap<>();
        after.put("applyNo", row.getApplyNo());
        after.put("status", STATUS_PENDING);
        after.put("entityType", row.getEntityType());
        after.put("shopName", row.getShopName());
        auditLogger.logBestEffort("application.submit", "shop_application", row.getApplyNo(), null, after);

        ShopApplicationVO vo = toVO(row);
        return vo;
    }

    /**
     * 撤回申请（T0-4）。
     *
     * <p>约束：仅本人（SQL 层再绑 {@code applicant_user_id}）、仅 {@code pending} 可撤回；
     * 已审批/已撤回/不存在 → 按 404 或 409 区分（见下）。撤回审计走 {@code logBestEffort}。
     *
     * @throws BizException 409/40901（已不在 pending，或非本人）或 404/40401（apply_no 不存在）
     */
    @Transactional
    public ShopApplicationVO withdraw(String applyNo) {
        if (applyNo == null || applyNo.isBlank()) {
            throw BizException.invalidParam("申请编号不能为空");
        }
        long userId = identity.id();
        // 先定位归属：不存在则 404（不泄露他人申请的存在性 → 统一 404）
        ShopApplicationMapper.ShopApplicationRow row = mapper.selectByApplyNo(applyNo.trim());
        if (row == null || row.getApplicantUserId() == null || row.getApplicantUserId() != userId) {
            throw BizException.notFound("入驻申请");
        }
        if (!STATUS_PENDING.equals(row.getStatus())) {
            throw new BizException(ErrorCode.CONFLICT, "当前状态不可撤回");
        }

        int affected = mapper.withdraw(row.getApplyNo(), userId);
        if (affected == 0) {
            // 并发窗口：已被另一请求撤回/审批，或归属已变
            throw new BizException(ErrorCode.CONFLICT, "当前状态不可撤回");
        }
        row.setStatus(STATUS_WITHDRAWN);

        Map<String, Object> before = new LinkedHashMap<>();
        before.put("applyNo", row.getApplyNo());
        before.put("status", STATUS_PENDING);
        Map<String, Object> after = new LinkedHashMap<>();
        after.put("applyNo", row.getApplyNo());
        after.put("status", STATUS_WITHDRAWN);
        auditLogger.logBestEffort("application.withdraw", "shop_application", row.getApplyNo(), before, after);

        log.info("入驻申请已撤回 userId={} applyNo={}", userId, row.getApplyNo());
        return toVO(row);
    }

    /** 我的申请：<b>只</b>按当前登录身份查询，忽略任何请求参数里的 userId（C-08）。 */
    public List<ShopApplicationVO> mine() {
        long userId = identity.id();
        List<ShopApplicationMapper.ShopApplicationRow> rows = mapper.selectMine(userId);
        List<ShopApplicationVO> result = new ArrayList<>();
        if (rows == null) {
            return result;
        }
        for (ShopApplicationMapper.ShopApplicationRow row : rows) {
            result.add(toVO(row));
        }
        return result;
    }

    /**
     * 必填与格式校验（T0-3 最小集：施工单 §10.4a 的三项必填）。
     *
     * <p>长度上限是**防御性**的：库是 STRICT 模式，超长会抛 1406 变成 500，
     * 提前拦成 400 更符合契约。完整的业务校验（company 必填 license_no 等）在 T0-4 补齐。
     */
    private Validated validate(ShopApplicationSubmitRequest request) {
        ShopApplicationSubmitRequest req = request == null
                ? ShopApplicationSubmitRequest.from(null)
                : request;

        String shopName = req.shopName();
        if (shopName == null) {
            throw BizException.invalidParam("店铺名称不能为空");
        }
        if (shopName.length() > MAX_SHOP_NAME) {
            throw BizException.invalidParam("店铺名称不能超过 " + MAX_SHOP_NAME + " 个字符");
        }

        String contactName = req.contactName();
        if (contactName == null) {
            throw BizException.invalidParam("联系人不能为空");
        }
        if (contactName.length() > MAX_CONTACT_NAME) {
            throw BizException.invalidParam("联系人不能超过 " + MAX_CONTACT_NAME + " 个字符");
        }

        String rawPhone = req.phone();
        if (rawPhone == null) {
            throw BizException.invalidParam("联系电话不能为空");
        }
        if (!PhoneNormalizer.isValid(rawPhone)) {
            throw BizException.invalidParam("联系电话格式不正确");
        }
        String phone = PhoneNormalizer.normalize(rawPhone);

        String entityType = req.entityTypeOrDefault();
        if (!ShopApplicationSubmitRequest.isKnownEntityType(entityType)) {
            throw BizException.invalidParam("主体类型只能是 personal 或 company");
        }

        String licenseNo = req.licenseNo();
        if (licenseNo != null && licenseNo.length() > MAX_LICENSE_NO) {
            throw BizException.invalidParam("营业执照号不能超过 " + MAX_LICENSE_NO + " 个字符");
        }
        // company 主体必须填营业执照号（T0-4 补全：施工单 §4.7）
        if ("company".equals(entityType) && (licenseNo == null || licenseNo.isBlank())) {
            throw BizException.invalidParam("企业主体须填写营业执照号");
        }
        if (req.intro() != null && req.intro().length() > 2000) {
            throw BizException.invalidParam("店铺简介过长");
        }

        return new Validated(shopName, contactName, phone, entityType, licenseNo, req.intro());
    }

    /** 校验后的入参：手机号已归一化为 11 位，其余字段已 trim。 */
    private record Validated(String shopName, String contactName, String phone,
                             String entityType, String licenseNo, String intro) {
    }

    private ShopApplicationVO toVO(ShopApplicationMapper.ShopApplicationRow row) {
        ShopApplicationVO vo = new ShopApplicationVO();
        vo.setApplyNo(row.getApplyNo());
        vo.setShopName(row.getShopName());
        vo.setEntityType(row.getEntityType());
        vo.setContactName(row.getContactName());
        vo.setContactPhone(maskPhone(row.getContactPhone()));
        vo.setStatus(row.getStatus());
        vo.setSubmittedAt(row.getSubmittedAt());
        vo.setDecidedAt(row.getDecidedAt());
        vo.setReviewNote(row.getReviewNote() == null ? "" : row.getReviewNote());
        return vo;
    }

    /**
     * 手机号只出掩码。解密失败（密钥轮换、历史脏数据）返回空串：
     * <b>绝不</b>回退到明文或密文，也不因为一个字段让整个"我的申请"列表 500。
     */
    private String maskPhone(byte[] cipherText) {
        if (cipherText == null || cipherText.length == 0 || phoneCipher == null) {
            return "";
        }
        try {
            return PhoneNormalizer.mask(phoneCipher.decrypt(cipherText));
        } catch (RuntimeException e) {
            log.warn("入驻申请手机号解密失败，返回空掩码");
            return "";
        }
    }
}
