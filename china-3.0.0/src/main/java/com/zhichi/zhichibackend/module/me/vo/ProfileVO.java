package com.zhichi.zhichibackend.module.me.vo;

import com.zhichi.zhichibackend.module.auth.vo.UserVM;
import lombok.Getter;
import lombok.Setter;

import java.util.List;

/**
 * 个人资料视图（技术方案 V2.1.1 §11：ProfileVM = UserVM + 资料字段）。
 *
 * <p>继承 {@link UserVM}：登录/会话/资料三处返回的身份字段口径完全一致，
 * 前端 {@code pages/profile-edit} 用同一份对象回填表单，不存在第二套结构。
 *
 * <p><b>为什么新增 {@code profileCity} 而不是复用 {@code city}</b>：
 * {@code UserVM.city} 有既定语义——匠人取店铺所在城市，顾客取资料城市；
 * 而 {@code user_profile.city} 是用户自己填写的资料城市。两者在匠人场景可能不同，
 * 若共用一个 JSON 字段必然互相覆盖（同一对象不能有两个同名属性），
 * 因此 {@code city} 保持 UserVM 原义，资料城市另用 {@code profileCity}。
 *
 * <p>{@code region} 是派生字段：由 {@code [province, profileCity, district]} 组成，
 * 三列全空时返回空数组，与三个列**双向可逆**（前端只读 region，不读三个单列）。
 *
 * <p>不含任何敏感信息：手机号只有掩码，不返回 HMAC、密文、密钥。
 */
@Getter
@Setter
public class ProfileVO extends UserVM {

    /** 男 / 女 / 保密 */
    private String gender;
    /** user_profile.province */
    private String province;
    /** user_profile.city（与 UserVM.city 区分，见类注释） */
    private String profileCity;
    /** user_profile.district */
    private String district;
    /** [province, profileCity, district]；三列全空时为 [] */
    private List<String> region;
    /** YYYY-MM-DD；未设置为 null */
    private String birthday;
    private String bio;
}
