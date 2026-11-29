package com.zhichi.zhichibackend.module.auth.vo;

import lombok.Data;

import java.util.List;

/**
 * 匠人身份授予 / 撤销的结果（P3 · 店铺与匠人审核）。
 *
 * <p>{@code changed=false} 表示"本来就是这个状态"（幂等命中），不是失败：
 * 重复授予/重复撤销都应该让运营看到"没变化"而不是报错，否则会把正常重试当成异常。
 */
@Data
public class ArtisanRoleVO {

    private Long userId;
    private String userNo;
    private String nickname;
    /** 变更后该账号的完整角色列表（admin / artisan / customer） */
    private List<String> roles;
    /** 变更后是否仍是匠人 */
    private Boolean artisan;
    /** 本次是否真的改了数据 */
    private Boolean changed;
}
