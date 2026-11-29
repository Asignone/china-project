package com.zhichi.zhichibackend.module.shopapplication.vo;

import lombok.Data;

import java.time.LocalDateTime;

/**
 * 入驻申请出参（T0-3）。
 *
 * <p>字段取舍：
 * <ul>
 *   <li>{@code applyNo} 是给用户看的唯一编号，也是后续撤回/审批的路径参数；</li>
 *   <li>{@code contactPhone} <b>只返回掩码</b>（{@code 138****0001}），密文与明文都不出网关；</li>
 *   <li>不返回 {@code applicantUserId} / {@code reviewerUserId} / {@code licenseNo}：前两者是内部标识，
 *       后者属资质信息，本阶段无展示需求。</li>
 * </ul>
 */
@Data
public class ShopApplicationVO {

    private String applyNo;
    private String shopName;
    private String entityType;
    private String contactName;
    /** 掩码手机号，如 138****0001；解密失败时为空串（不抛异常、不回退明文）。 */
    private String contactPhone;
    /** pending / approved / rejected / withdrawn */
    private String status;
    private LocalDateTime submittedAt;
    private LocalDateTime decidedAt;
    private String reviewNote;
}
