package com.zhichi.zhichibackend.module.admin.service;

import com.zhichi.zhichibackend.common.api.PageResult;
import com.zhichi.zhichibackend.common.exception.BizException;
import com.zhichi.zhichibackend.common.security.PhoneCipher;
import com.zhichi.zhichibackend.common.security.PhoneNormalizer;
import com.zhichi.zhichibackend.module.admin.dto.ApplicationAuditQuery;
import com.zhichi.zhichibackend.module.admin.vo.AdminShopApplicationVO;
import com.zhichi.zhichibackend.module.shopapplication.mapper.ShopApplicationMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * 入驻申请 · 审核台只读队列（P3 · 店铺与匠人审核）。
 *
 * <p><b>职责边界</b>：只做"看"，不做"判"。审批决策仍然只有
 * {@link ShopApplicationDecideService#decide} 一个入口（行锁 + 三处一致 + 必写审计），
 * 本类<b>不提供</b>任何改状态的方法，避免审核出现第二条写入路径。
 *
 * <p><b>PII</b>：手机号在库里是密文 {@code contact_phone}，本类解密后只输出掩码；
 * 解密失败返回空串（与 {@code ShopApplicationService} 完全一致的口径），
 * 不因为一个字段让整页 500，也绝不回退明文。
 */
@Service
public class ShopApplicationQueryService {

    private static final Logger log = LoggerFactory.getLogger(ShopApplicationQueryService.class);

    /** 与库注释一致，不接受别名。 */
    private static final Set<String> ALL_STATUS = new LinkedHashSet<>(
            List.of("pending", "approved", "rejected", "withdrawn"));

    private final ShopApplicationMapper mapper;
    private final PhoneCipher phoneCipher;

    public ShopApplicationQueryService(ShopApplicationMapper mapper, PhoneCipher phoneCipher) {
        this.mapper = mapper;
        this.phoneCipher = phoneCipher;
    }

    /**
     * 审核队列分页。
     *
     * @param query 状态 / 关键词 / 分页；{@code status=null} 表示全部
     */
    public PageResult<AdminShopApplicationVO> list(ApplicationAuditQuery query) {
        ApplicationAuditQuery q = query == null ? new ApplicationAuditQuery() : query;
        if (q.getStatus() != null && !ALL_STATUS.contains(q.getStatus())) {
            throw BizException.invalidParam("不支持的状态筛选：" + q.getStatus()
                    + "（可选 " + String.join("/", ALL_STATUS) + "）");
        }

        long total = mapper.countForAudit(q.getStatus(), q.getKeyword());
        if (total == 0) {
            return PageResult.of(List.of(), 0, q.getPage(), q.getPageSize());
        }

        List<ShopApplicationMapper.AdminApplicationRow> rows =
                mapper.selectForAudit(q.getStatus(), q.getKeyword(), q.offset(), q.getPageSize());
        List<AdminShopApplicationVO> list = new ArrayList<>(rows.size());
        for (ShopApplicationMapper.AdminApplicationRow row : rows) {
            list.add(toVO(row));
        }
        return PageResult.of(list, total, q.getPage(), q.getPageSize());
    }

    private AdminShopApplicationVO toVO(ShopApplicationMapper.AdminApplicationRow row) {
        AdminShopApplicationVO vo = new AdminShopApplicationVO();
        vo.setApplyNo(row.getApplyNo());
        vo.setApplicantUserId(row.getApplicantUserId());
        vo.setApplicantUserNo(nullToEmpty(row.getApplicantUserNo()));
        vo.setApplicantNickname(nullToEmpty(row.getApplicantNickname()));
        vo.setEntityType(row.getEntityType());
        vo.setShopName(row.getShopName());
        vo.setContactName(row.getContactName());
        vo.setContactPhone(maskPhone(row.getContactPhone()));
        vo.setLicenseNo(nullToEmpty(row.getLicenseNo()));
        vo.setIntro(nullToEmpty(row.getIntro()));
        vo.setStatus(row.getStatus());
        vo.setSubmittedAt(row.getSubmittedAt());
        vo.setDecidedAt(row.getDecidedAt());
        vo.setReviewNote(nullToEmpty(row.getReviewNote()));
        vo.setReviewerUserId(row.getReviewerUserId());
        return vo;
    }

    /** 只出掩码；解密失败或未配置密钥时返回空串，绝不回退明文/密文。 */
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

    private static String nullToEmpty(String v) {
        return v == null ? "" : v;
    }
}
