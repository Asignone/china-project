package com.zhichi.zhichibackend.module.admin.vo;

import lombok.Data;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 用户管理列表项（P3 · 用户管理）。
 *
 * <p><b>不含手机号/证件</b>：PII 不出后台列表。需要定位具体人时用 {@code userNo}（对外编号），
 * 需要联系时走既有审批/客服流程。
 */
@Data
public class AdminAccountVO {

    private Long id;
    /** 对外用户编号（U 开头） */
    private String userNo;
    private String nickname;
    /** active / disabled */
    private String status;
    private String statusText;
    /** 1=开发测试账号，不参与正式统计 */
    private Boolean isTest;
    /** 角色码列表：admin / artisan / customer */
    private List<String> roles;
    /** 作为店主的店铺数（未软删） */
    private Integer shopCount;
    private LocalDateTime lastLoginAt;
    private LocalDateTime createdAt;
}
