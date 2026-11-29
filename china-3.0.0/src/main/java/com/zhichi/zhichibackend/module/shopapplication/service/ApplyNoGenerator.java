package com.zhichi.zhichibackend.module.shopapplication.service;

import com.zhichi.zhichibackend.common.exception.BizException;
import com.zhichi.zhichibackend.common.exception.ErrorCode;
import com.zhichi.zhichibackend.module.shopapplication.mapper.ShopApplicationMapper;
import org.springframework.stereotype.Component;

/**
 * 申请单号生成器（T0-3）。
 *
 * <p>规则：{@code SQ} + 数据库侧唯一序列（见 {@code ShopApplicationMapper.selectSequence}），
 * 总长 ≤ 32，满足 {@code shop_application.apply_no VARCHAR(32)} 与 {@code uk_apply_no}。
 *
 * <p><b>唯一封装点</b>：T0-4 若要求"可读日期序列"（如 {@code SQ20261112000001}），
 * 只改本类即可，调用方与 Mapper 都不用动。这样避免把序列规则散落到 Service 里。
 *
 * <p>为什么不用自增 id：施工单 §12.1 明确禁止——id 是内部主键，外泄等于公开业务量，
 * 且会让"编号"与"主键"绑死，后续迁移无法解耦。
 */
@Component
public class ApplyNoGenerator {

    static final String PREFIX = "SQ";
    /** 与 DDL 的 VARCHAR(32) 对齐；超长说明序列实现被换坏，属于编码错误，直接 fail-fast。 */
    private static final int MAX_LENGTH = 32;

    private final ShopApplicationMapper mapper;

    public ApplyNoGenerator(ShopApplicationMapper mapper) {
        this.mapper = mapper;
    }

    public String next() {
        String sequence = mapper.selectSequence();
        if (sequence == null || sequence.isBlank()) {
            throw new BizException(ErrorCode.INTERNAL_ERROR, "申请单号生成失败，请稍后重试");
        }
        String applyNo = PREFIX + sequence.trim();
        if (applyNo.length() > MAX_LENGTH) {
            throw new BizException(ErrorCode.INTERNAL_ERROR, "申请单号生成失败，请稍后重试");
        }
        return applyNo;
    }
}
