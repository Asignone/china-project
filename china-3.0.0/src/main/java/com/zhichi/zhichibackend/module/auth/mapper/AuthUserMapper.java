package com.zhichi.zhichibackend.module.auth.mapper;

import lombok.Data;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 登录链路专用的账号/身份/角色读写。
 *
 * <p>只覆盖 T09 需要的语句：按身份哈希查账号、查角色、查店主店铺、建号五表插入、更新登录时间。
 * 不承担资料读写（T14）与后台账号管理（P7）。
 */
@Mapper
public interface AuthUserMapper {

    /** 按 (provider, identity_key_hash) 查账号；未命中返回 null */
    IdentityAccountRow selectByPhoneHash(@Param("hash") String hash);

    /** 按账号主键查账号 + 手机身份密文（供会话恢复）；未命中返回 null */
    IdentityAccountRow selectByUserId(@Param("userId") long userId);

    /**
     * 按对外编号（{@code U} 开头）反查内部主键（P3 · 匠人审核）。
     *
     * <p>为什么需要：审核台的列表里给人看的是 {@code user_no}，运营拿着编号来授予/撤销时
     * 不该要求对方再查一次 id。只回主键，不把整行带出来。
     *
     * @return 不存在返回 null
     */
    Long selectIdByUserNo(@Param("userNo") String userNo);

    /** 账号的角色码；无角色返回空列表（不返回 null） */
    List<String> selectRoles(@Param("userId") long userId);

    /** 店主店铺信息（仅 artisan 需要）；无店返回 null */
    ShopRow selectShopByOwner(@Param("userId") long userId);

    /** 资料（省市），用于填充 UserVM.city */
    ProfileRow selectProfile(@Param("userId") long userId);

    int insertAccount(AccountInsert row);

    int insertIdentity(@Param("userId") long userId,
                       @Param("provider") String provider,
                       @Param("hash") String hash,
                       @Param("encrypted") byte[] encrypted);

    int insertRole(@Param("userId") long userId, @Param("roleCode") String roleCode);

    /**
     * 授予角色并记录授予人（T0-5 审批授予 artisan）。
     *
     * <p>与 {@link #insertRole} 的区别：带 {@code granted_by}（审批管理员 id）。
     * {@code uk_user_role(user_id,role_code)} 兜底，重复授予会报唯一冲突（上层幂等处理）。
     */
    int insertRoleWithGrant(@Param("userId") long userId,
                            @Param("roleCode") String roleCode,
                            @Param("grantedBy") long grantedBy);

    /**
     * 撤销角色（T0-5 artisan 撤销）。物理删除（角色是状态数据，不是审计数据）。
     *
     * @return 受影响行数；0 表示原本无此角色（幂等）
     */
    int deleteRole(@Param("userId") long userId, @Param("roleCode") String roleCode);

    int insertProfile(@Param("userId") long userId);

    /** 表名是 user_privacy_setting（不是 user_privacy） */
    int insertPrivacySetting(@Param("userId") long userId);

    int updateLastLogin(@Param("userId") long userId);

    /** 身份 + 账号的联表结果 */
    @Data
    class IdentityAccountRow {
        private Long userId;
        private String userNo;
        private String nickname;
        private String avatarUrl;
        private String status;
        private Boolean isTest;
        private LocalDateTime deletedAt;
        private byte[] encryptedValue;
    }

    @Data
    class ShopRow {
        private String shopNo;
        private String name;
        private String levelCode;
        private String city;
    }

    @Data
    class ProfileRow {
        private String province;
        private String city;
        private String district;
    }

    /** 建号入参；id 由 useGeneratedKeys 回填 */
    @Data
    class AccountInsert {
        private Long id;
        private String userNo;
        private String nickname;
        private String status;
        private Boolean isTest;
    }
}
