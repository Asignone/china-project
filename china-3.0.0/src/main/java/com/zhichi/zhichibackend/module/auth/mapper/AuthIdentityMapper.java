package com.zhichi.zhichibackend.module.auth.mapper;

import lombok.Data;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;

/**
 * 登录标识（{@code user_identity}）的读侧补充（W6-2）。
 *
 * <p><b>为什么不加进 {@link AuthUserMapper}</b>：那个接口是登录链路的既有契约，
 * 5 个既有测试用内存 stub 实现它；往里加方法会让每个 stub 都要跟着改一遍
 * （机械改动，且会掩盖真正的行为变化）。因此 W6-2 的"按微信查号"与"查当前账号的某类身份"
 * 单独放在这里，改动面收敛到新文件。
 *
 * <p>两条语句的 {@code provider} 都是写死常量，调用方无法传错 provider 去命中别人的身份。
 */
@Mapper
public interface AuthIdentityMapper {

    /** 按 openid 摘要查账号（provider 写死 {@code wechat}）；未命中返回 null。 */
    WechatAccountRow selectByWechatHash(@Param("hash") String hash);

    /**
     * 当前账号是否已有某类身份。
     *
     * @return 身份行 id；未绑定返回 null
     */
    Long selectIdentityId(@Param("userId") long userId, @Param("provider") String provider);

    /** 微信账号行（字段与 {@code AuthUserMapper.IdentityAccountRow} 同构，但只服务本接口）。 */
    @Data
    class WechatAccountRow {
        private Long userId;
        private String userNo;
        private String nickname;
        private String avatarUrl;
        private String status;
        private Boolean isTest;
        private LocalDateTime deletedAt;
    }
}
