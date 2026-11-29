package com.zhichi.zhichibackend.module.admin.vo;

import lombok.Data;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 用户详情（P3 用户管理补口）。
 *
 * <p>列表只回答"这个账号存在吗、能用吗"；详情回答"他在平台上有什么业务"：
 * 店铺归属、下单数、售后数、评价数、地址数。
 *
 * <p><b>仍然不含 PII</b>：不返回手机号、证件、地址明细。地址只给<b>条数</b>，
 * 因为后台做的是"账号治理"，不是查人。
 */
@Data
public class AdminAccountDetailVO {

    private Long id;
    private String userNo;
    private String nickname;
    private String status;
    private String statusText;
    private Boolean isTest;
    private List<String> roles;
    private LocalDateTime lastLoginAt;
    private LocalDateTime createdAt;

    /** 作为店主的店铺（未软删） */
    private List<ShopVO> shops;
    private long shopCount;
    private long orderCount;
    private long aftersaleCount;
    private long reviewCount;
    private long addressCount;

    @Data
    public static class ShopVO {
        private Long id;
        private String shopNo;
        private String name;
        private String status;
        private String levelCode;
    }
}
