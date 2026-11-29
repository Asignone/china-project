package com.zhichi.zhichibackend.module.me.service;

import com.zhichi.zhichibackend.common.constant.ShopLevels;
import com.zhichi.zhichibackend.common.exception.BizException;
import com.zhichi.zhichibackend.common.exception.ErrorCode;
import com.zhichi.zhichibackend.common.security.PhoneCipher;
import com.zhichi.zhichibackend.common.security.PhoneNormalizer;
import com.zhichi.zhichibackend.module.auth.mapper.AuthUserMapper;
import com.zhichi.zhichibackend.module.me.dto.ProfilePatchRequest;
import com.zhichi.zhichibackend.module.me.mapper.MeProfileMapper;
import com.zhichi.zhichibackend.module.me.vo.ProfileVO;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;

/**
 * 当前用户资料读写（技术方案 V2.1.1 §11 / T14）。
 *
 * <p><b>身份来源</b>：{@code userId} 只由 Controller 从已验签的 {@code SecurityContext}
 * 取出后传入，本类不读任何请求参数，也不存在"按 userId 查询他人资料"的入口。
 *
 * <p><b>与 AuthService 的关系</b>：账号/角色/店铺的**查询**全部复用
 * {@link AuthUserMapper} 的既有语句；但 view model 装配在本类独立实现
 * （{@code AuthService.buildUser} 是 private 且在登录事务里，直接调用会越界，
 * 把它改成 public 又会把两个业务域的职责混在一起）。装配规则与登录保持一致：
 * {@code city} 对匠人取店铺城市、对其余角色取资料城市。
 *
 * <p><b>事务边界</b>：PATCH 的 {@code user_account} 与 {@code user_profile} 更新同处一个事务，
 * 任一语句失败整体回滚，不会出现"昵称改了、地区没改"的半更新。
 */
@Service
public class MeProfileService {

    private static final Logger log = LoggerFactory.getLogger(MeProfileService.class);

    /** user_profile.gender 的列默认值。 */
    private static final String DEFAULT_GENDER = "保密";

    /** 昵称首字兜底（与登录接口一致）。 */
    private static final String AVATAR_FALLBACK = "瓷";

    private final AuthUserMapper userMapper;
    private final MeProfileMapper meMapper;
    private final PhoneCipher phoneCipher;

    public MeProfileService(AuthUserMapper userMapper,
                            MeProfileMapper meMapper,
                            PhoneCipher phoneCipher) {
        this.userMapper = userMapper;
        this.meMapper = meMapper;
        this.phoneCipher = phoneCipher;
    }

    /** 读取当前用户资料。资料行缺失时返回默认值，不抛错也不返回残缺身份。 */
    public ProfileVO getProfile(long userId) {
        AuthUserMapper.IdentityAccountRow account = requireUsableAccount(userId);
        MeProfileMapper.ProfileRow profile = meMapper.selectProfile(userId);
        return assemble(account, profile);
    }

    /**
     * 修改当前用户资料：只写六个允许字段，返回更新后的完整资料。
     *
     * <p>校验已在 {@link ProfilePatchRequest#from} 完成——到这里说明所有值都合法，
     * 因此不存在"改了前半段才失败"的部分更新。
     */
    @Transactional
    public ProfileVO patchProfile(long userId, ProfilePatchRequest patch) {
        // 事务内再确认一次账号可用：过滤器有过 5 分钟状态缓存，缓存窗口内可能刚好被禁用
        requireUsableAccount(userId);

        if (patch.hasAccountChanges()) {
            meMapper.updateAccount(userId,
                    patch.isNicknamePresent() ? patch.getNickname() : null,
                    patch.isAvatarUrlPresent() ? patch.getAvatarUrl() : null);
        }

        if (patch.hasProfileChanges()) {
            // 补齐放在更新之前：单条原子语句，并发下不会产生重复行
            meMapper.insertProfileIfAbsent(userId);

            String province = null;
            String city = null;
            String district = null;
            if (patch.isRegionPresent()) {
                List<String> region = patch.getRegion();
                // region=[] → 三列全部写空串（清空）；长度为 3 时按省市区顺序落库
                province = region.isEmpty() ? "" : region.get(0);
                city = region.isEmpty() ? "" : region.get(1);
                district = region.isEmpty() ? "" : region.get(2);
            }

            meMapper.updateProfile(userId,
                    patch.isGenderPresent() ? patch.getGender() : null,
                    province,
                    city,
                    district,
                    patch.isBirthdayPresent() ? patch.getBirthday() : null,
                    patch.isBirthdayPresent(),
                    patch.isBioPresent() ? patch.getBio() : null);
        }

        log.info("资料更新 userId={} account={} profile={}",
                userId, patch.hasAccountChanges(), patch.hasProfileChanges());
        return getProfile(userId);
    }

    // ------------------------------------------------------------------ 内部

    /**
     * 账号必须存在、未软删、状态 active。
     *
     * <p>过滤器的账号状态缓存有 300s 窗口，本接口在缓存窗口内仍可能被调用，
     * 因此这里再做一次数据库判定，保证不返回已禁用账号的资料（fail-closed）。
     */
    private AuthUserMapper.IdentityAccountRow requireUsableAccount(long userId) {
        AuthUserMapper.IdentityAccountRow account = userMapper.selectByUserId(userId);
        if (account == null || account.getDeletedAt() != null
                || !"active".equalsIgnoreCase(account.getStatus())) {
            throw new BizException(ErrorCode.ACCOUNT_DISABLED);
        }
        return account;
    }

    /**
     * 装配 ProfileVO。字段顺序/语义与登录接口的 UserVM 一致，额外补资料列。
     *
     * <p>无店铺的匠人是真实存在的数据（当前库中就有 1 个），必须给
     * {@code shopId=null / level=""/levelText=""}，不能因为找不到店铺而中断。
     */
    private ProfileVO assemble(AuthUserMapper.IdentityAccountRow account, MeProfileMapper.ProfileRow profile) {
        long userId = account.getUserId();
        List<String> roles = userMapper.selectRoles(userId);
        boolean isAdmin = roles.contains("admin");
        boolean isArtisan = roles.contains("artisan");

        String nickname = account.getNickname() == null ? "" : account.getNickname();
        String encryptedPhone = phoneCipher.decrypt(account.getEncryptedValue());

        String province = profile == null ? "" : nullToEmpty(profile.getProvince());
        String profileCity = profile == null ? "" : nullToEmpty(profile.getCity());
        String district = profile == null ? "" : nullToEmpty(profile.getDistrict());

        ProfileVO vo = new ProfileVO();
        vo.setId(userId);
        vo.setUserNo(account.getUserNo());
        vo.setNickname(nickname);
        vo.setAvatarUrl(nullToEmpty(account.getAvatarUrl()));
        vo.setAvatarText(nickname.isEmpty() ? AVATAR_FALLBACK : nickname.substring(0, 1));
        // 手机号只给掩码；解密失败时 decrypt 返回空串，mask 也返回空串，不抛错
        vo.setPhoneMask(PhoneNormalizer.mask(encryptedPhone));
        vo.setRole(isAdmin ? "admin" : (isArtisan ? "artisan" : "customer"));
        vo.setRoles(roles);
        vo.setIsAdmin(isAdmin);
        vo.setIsArtisan(isArtisan);
        vo.setStatus(account.getStatus());
        vo.setIsTest(Boolean.TRUE.equals(account.getIsTest()));

        // 默认值与登录一致；匠人有店铺时再覆盖
        vo.setLevel("");
        vo.setLevelText("");
        vo.setArtisanName("");
        vo.setShopId(null);
        String city = profileCity;

        if (isArtisan) {
            AuthUserMapper.ShopRow shop = userMapper.selectShopByOwner(userId);
            if (shop != null) {
                vo.setShopId(shop.getShopNo());
                vo.setLevel(nullToEmpty(shop.getLevelCode()));
                vo.setLevelText(ShopLevels.text(shop.getLevelCode()));
                vo.setArtisanName(nickname);
                city = nullToEmpty(shop.getCity());
            }
        }
        vo.setCity(city);
        vo.setProfileCity(profileCity);

        vo.setGender(profile == null ? DEFAULT_GENDER : defaultIfEmpty(profile.getGender(), DEFAULT_GENDER));
        vo.setProvince(province);
        vo.setDistrict(district);
        vo.setRegion(buildRegion(province, profileCity, district));
        vo.setBirthday(profile == null || profile.getBirthday() == null
                ? null : profile.getBirthday().toString());
        vo.setBio(profile == null ? "" : nullToEmpty(profile.getBio()));
        return vo;
    }

    /** 三列全空 → []；否则原样返回三项（允许中间项为空串，保证与列双向可逆）。 */
    private static List<String> buildRegion(String province, String city, String district) {
        if (province.isEmpty() && city.isEmpty() && district.isEmpty()) {
            return List.of();
        }
        List<String> region = new ArrayList<>(3);
        region.add(province);
        region.add(city);
        region.add(district);
        return List.copyOf(region);
    }

    private static String nullToEmpty(String value) {
        return value == null ? "" : value;
    }

    private static String defaultIfEmpty(String value, String fallback) {
        return value == null || value.isBlank() ? fallback : value;
    }
}
