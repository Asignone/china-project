package com.zhichi.zhichibackend.module.content.service;

import com.zhichi.zhichibackend.common.exception.BizException;
import com.zhichi.zhichibackend.common.exception.ErrorCode;
import com.zhichi.zhichibackend.module.content.mapper.ActivityMapper;
import org.springframework.stereotype.Component;

/**
 * 活动编号生成器（P6 · C 线）。
 *
 * <p>规则：{@code AC} + 数据库侧唯一序列（{@link ActivityMapper#selectSequence()}，UUID_SHORT），
 * 总长 ≤ 32，满足 {@code operation_activity.activity_no VARCHAR(32)} 与 {@code uk_activity_no}。
 *
 * <p>与入驻申请 {@code ApplyNoGenerator} 同一套做法：编号生成收敛在一个类里，
 * 不用自增 id 当业务编号（id 是内部主键，外泄等于公开业务量）。
 */
@Component
public class ActivityNoGenerator {

    static final String PREFIX = "AC";
    private static final int MAX_LENGTH = 32;

    private final ActivityMapper mapper;

    public ActivityNoGenerator(ActivityMapper mapper) {
        this.mapper = mapper;
    }

    public String next() {
        String sequence = mapper.selectSequence();
        if (sequence == null || sequence.isBlank()) {
            throw new BizException(ErrorCode.INTERNAL_ERROR, "活动编号生成失败，请稍后重试");
        }
        String no = PREFIX + sequence.trim();
        if (no.length() > MAX_LENGTH) {
            throw new BizException(ErrorCode.INTERNAL_ERROR, "活动编号生成失败，请稍后重试");
        }
        return no;
    }
}
