package com.zhichi.zhichibackend.module.admin.mapper;

import lombok.Data;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 平台后台 · 用户管理数据访问（P3 · 用户管理）。
 *
 * <p><b>不查任何 PII</b>：不 JOIN {@code user_identity}，不取 {@code encrypted_value}，
 * 也不取手机号哈希。后台需要的是"这个账号能不能用、是什么角色"，不是"他的手机号"。
 * 需要联系用户时走既有审批/客服流程，不靠列表接口外发号码。
 *
 * <p>角色用 {@code GROUP_CONCAT} 一次带回，避免列表页对每个账号再查一次 {@code user_role}。
 */
@Mapper
public interface AdminAccountMapper {

    /** 账号总数（不含已注销）。 */
    long countAccounts(@Param("role") String role,
                       @Param("status") String status,
                       @Param("keyword") String keyword,
                       @Param("isTest") Boolean isTest);

    /** 账号分页（不含已注销）：含角色串与店铺数。 */
    List<AccountRow> selectAccounts(@Param("role") String role,
                                    @Param("status") String status,
                                    @Param("keyword") String keyword,
                                    @Param("isTest") Boolean isTest,
                                    @Param("offset") int offset,
                                    @Param("limit") int limit);

    /** 单账号（改状态后回完整对象）。 */
    AccountRow selectAccount(@Param("userId") long userId);

    /**
     * 单账号详情（用户管理的"用户业务信息查询"）。
     *
     * <p>只取计数与对外编号，不 JOIN {@code user_identity}、不取手机号密文。
     * 计数用于回答"这个人在平台上有多少业务痕迹"，不用于画像。
     */
    DetailRow selectDetail(@Param("userId") long userId);

    /** 该账号作为店主的店铺（未软删）。 */
    List<OwnerShopRow> selectOwnedShops(@Param("userId") long userId);

    /** 锁账号行（状态变更串行化）。 */
    AccountRow selectAccountForUpdate(@Param("userId") long userId);

    /**
     * 带源状态谓词的状态更新（只改 {@code status}，不动 {@code deleted_at}）。
     *
     * @return 受影响行数；0 = 已被并发修改或账号已注销
     */
    int updateStatus(@Param("userId") long userId,
                     @Param("from") String from,
                     @Param("to") String to);

    /** 账号行。 */
    @Data
    class AccountRow {        private Long id;
        private String userNo;
        private String nickname;
        /** active / disabled / deleted */
        private String status;
        private Boolean isTest;
        private LocalDateTime lastLoginAt;
        private LocalDateTime createdAt;
        private LocalDateTime deletedAt;
        /** 逗号分隔，按 admin → artisan → customer 排序；无角色为 null */
        private String rolesCsv;
        /** 作为店主且未软删的店铺数 */
        private Integer shopCount;
    }

    /** 详情行：账号基础字段 + 业务计数（均排除软删）。 */
    @Data
    class DetailRow {
        private Long id;
        private String userNo;
        private String nickname;
        private String status;
        private Boolean isTest;
        private LocalDateTime lastLoginAt;
        private LocalDateTime createdAt;
        private String rolesCsv;
        private Integer shopCount;
        /** 作为买家的订单数 */
        private Long orderCount;
        /** 作为申请人的售后单数 */
        private Long aftersaleCount;
        /** 写过的评价数 */
        private Long reviewCount;
        /** 收货地址数 */
        private Long addressCount;
    }

    /** 该账号作为店主的店铺行。 */
    @Data
    class OwnerShopRow {
        private Long id;
        private String shopNo;
        private String name;
        private String status;
        private String levelCode;
    }
}
