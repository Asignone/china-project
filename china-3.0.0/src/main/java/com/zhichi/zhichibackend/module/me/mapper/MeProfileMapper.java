package com.zhichi.zhichibackend.module.me.mapper;

import lombok.Data;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDate;

/**
 * 个人资料读写（T14）。
 *
 * <p>只覆盖 {@code user_profile} 的读写与 {@code user_account} 的两个可改列。
 * 账号、角色、店铺的查询一律复用 {@code AuthUserMapper}（selectByUserId / selectRoles /
 * selectShopByOwner），避免同一张表存在两份不一致的查询。
 *
 * <p>所有语句参数绑定，无字符串拼接。
 */
@Mapper
public interface MeProfileMapper {

    /** 完整资料行（含 gender/birthday/bio，AuthUserMapper.ProfileRow 只有省市）；缺失返回 null */
    ProfileRow selectProfile(@Param("userId") long userId);

    /** 只更新传入的列；两列都为 null 时不应调用本方法 */
    int updateAccount(@Param("userId") long userId,
                      @Param("nickname") String nickname,
                      @Param("avatarUrl") String avatarUrl);

    /** 只更新传入的列；birthdaySet 单独标记，因为 null 代表"清空"而不是"不改" */
    int updateProfile(@Param("userId") long userId,
                      @Param("gender") String gender,
                      @Param("province") String province,
                      @Param("city") String city,
                      @Param("district") String district,
                      @Param("birthday") LocalDate birthday,
                      @Param("birthdaySet") boolean birthdaySet,
                      @Param("bio") String bio);

    /**
     * 事务内补齐资料行：主键冲突时不做任何修改。
     *
     * <p>用 {@code ON DUPLICATE KEY UPDATE user_id = user_id} 而不是先查后插：
     * 后者在并发下会撞主键报错或插入重复行；本写法是单条原子语句，
     * 命中已有行时为 no-op（值未变化，不会触发 updated_at 刷新）。
     */
    int insertProfileIfAbsent(@Param("userId") long userId);

    @Data
    class ProfileRow {
        private Long userId;
        private String gender;
        private String province;
        /** user_profile.city */
        private String city;
        private String district;
        private LocalDate birthday;
        private String bio;
    }
}
