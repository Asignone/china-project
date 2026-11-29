package com.zhichi.zhichibackend.module.admin.vo;

import lombok.Data;

import java.time.LocalDateTime;

/**
 * 入驻审批出参（T0-5）。
 *
 * <p>只回决策结果，不泄露申请人手机号/资质等内部信息。
 */
@Data
public class ShopApplicationDecideVO {

    private String applyNo;
    /** approved / rejected */
    private String status;
    private LocalDateTime decidedAt;
    private String reviewNote;
}
