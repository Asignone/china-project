package com.zhichi.zhichibackend.module.admin.vo;

import lombok.Data;

import java.time.LocalDateTime;

/**
 * 入驻申请 · 审核台列表项（P3 · 店铺与匠人审核）。
 *
 * <p>与匠人端 {@code ShopApplicationVO} 的差异只有一个方向：<b>管理端能看到申请人是谁</b>，
 * 因此多出 {@code applicantUserId / applicantUserNo / applicantNickname} 三个字段，
 * 用于判断"是不是同一个人反复提交"。
 *
 * <p><b>仍然不给明文手机号</b>：{@code contactPhone} 只出掩码（{@code 138****0001}）。
 * 审核确实需要联系申请人时，走线下已知渠道；接口层面不做明文外发，与
 * {@code ShopApplicationService#maskPhone} 同一口径。
 */
@Data
public class AdminShopApplicationVO {

    private String applyNo;
    private Long applicantUserId;
    /** 对外用户编号（U 开头），便于与用户管理页对照 */
    private String applicantUserNo;
    private String applicantNickname;
    /** personal / company */
    private String entityType;
    private String shopName;
    private String contactName;
    /** 掩码手机号；解密失败时为空串（不抛异常、不回退明文） */
    private String contactPhone;
    /** 企业主体的营业执照号；个人主体为空串 */
    private String licenseNo;
    private String intro;
    /** pending / approved / rejected / withdrawn */
    private String status;
    private LocalDateTime submittedAt;
    private LocalDateTime decidedAt;
    private String reviewNote;
    /** 审批人账号 id；未审批为 null */
    private Long reviewerUserId;
}
