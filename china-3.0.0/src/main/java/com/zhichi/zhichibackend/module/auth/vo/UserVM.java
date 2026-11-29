package com.zhichi.zhichibackend.module.auth.vo;

import lombok.Data;

import java.util.List;

/**
 * 登录用户视图（技术方案 V2.1.1 §11 的 UserVM）。
 *
 * <p>字段与小程序 {@code services/account.service.js} 的实际读取点对齐：
 * {@code nickname / avatarUrl / avatarText / phoneMask / role / roles / isArtisan / isAdmin /
 * level / levelText / city / artisanName / shopId}。
 *
 * <p>不含任何敏感信息：手机号只给掩码，<b>不返回 HMAC、密文、密钥、验证码</b>。
 */
@Data
public class UserVM {

    private Long id;
    private String userNo;
    private String nickname;
    private String avatarUrl;
    /** 头像占位字：昵称首字 */
    private String avatarText;
    /** 138****0001 */
    private String phoneMask;
    /** 主角色：admin > artisan > customer */
    private String role;
    private List<String> roles;
    private Boolean isArtisan;
    private Boolean isAdmin;
    /** 匠人等级码（cert/premium/master），非匠人为空串 */
    private String level;
    /** 等级文案 */
    private String levelText;
    private String city;
    /** 匠人展示名（取账号昵称），非匠人为空串 */
    private String artisanName;
    /** 店铺对外编号（S 开头），非匠人为 null */
    private String shopId;
    private String status;
    private Boolean isTest;
}
