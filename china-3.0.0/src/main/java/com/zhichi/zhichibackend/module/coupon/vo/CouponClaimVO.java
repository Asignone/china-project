package com.zhichi.zhichibackend.module.coupon.vo;

import lombok.Getter;
import lombok.Setter;

import java.time.LocalDateTime;

/**
 * 领券结果（W6-3）。
 *
 * <p>只回"我领到的那张券"的最小信息：模板内容由 GET 模板（未来实装）提供，
 * 这里重复一份会让"模板改了但券里还是旧值"的误解出现。
 */
@Getter
@Setter
public class CouponClaimVO {

    private String id;
    private String couponNo;
    private String templateId;
    /** unused / used / expired */
    private String status;
    private LocalDateTime claimedAt;
    private LocalDateTime expiresAt;
}
