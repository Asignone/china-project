package com.zhichi.zhichibackend.module.me.dto;

import com.zhichi.zhichibackend.common.exception.BizException;

import java.net.URI;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.format.ResolverStyle;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * {@code PATCH /me/profile} 的请求校验（技术方案 V2.1.1 §11 / T14）。
 *
 * <p>为什么不用 {@code @Valid} + 全局 Jackson 配置来做：
 * <ol>
 *   <li>本接口必须区分「字段未传」与「字段传空值」——未传不改、传空值才清空。
 *       普通 DTO 绑定无法表达这个差别（null 既可能是未传，也可能是显式 null）；</li>
 *   <li>必须**显式拒绝** userId / role / status 等越权字段；
 *       全局放宽未知字段策略会同时影响其它接口。</li>
 * </ol>
 * 因此这里直接对原始 {@code Map} 做白名单校验，校验全部通过后才允许落库，
 * 保证「要么全成功、要么一个字段都不改」。
 *
 * <p>六个允许字段：{@code nickname, avatarUrl, gender, region, birthday, bio}。
 * 其它任何键一律 400/40001，并回带字段名（便于前端定位，不泄露任何数据）。
 */
public final class ProfilePatchRequest {

    /** 白名单：只有这六个键能进入数据库。 */
    private static final Set<String> ALLOWED_KEYS = Set.of(
            "nickname", "avatarUrl", "gender", "region", "birthday", "bio");

    /** 性别字典（与 user_profile.gender 默认值 '保密' 一致）。 */
    private static final Set<String> GENDERS = Set.of("男", "女", "保密");

    private static final int NICKNAME_MAX_CHARS = 12;
    private static final int REGION_PART_MAX_CHARS = 32;
    private static final int BIO_MAX_CHARS = 255;
    private static final int AVATAR_URL_MAX_CHARS = 512;

    /** 严格日期解析：{@code uuuu} 才能配合 STRICT（{@code yyyy} 在 STRICT 下要求纪元）。 */
    private static final DateTimeFormatter DATE_FORMAT =
            DateTimeFormatter.ofPattern("uuuu-MM-dd").withResolverStyle(ResolverStyle.STRICT);

    private boolean nicknamePresent;
    private String nickname;

    private boolean avatarUrlPresent;
    private String avatarUrl;

    private boolean genderPresent;
    private String gender;

    private boolean regionPresent;
    /** region=[] 表示清空，此时三列写空串 */
    private List<String> region;

    private boolean birthdayPresent;
    /** null 表示清空（数据库写 NULL） */
    private LocalDate birthday;

    private boolean bioPresent;
    private String bio;

    private ProfilePatchRequest() {
    }

    /**
     * 解析并校验请求体。任一项不合法立即抛 400/40001，<b>不产生任何数据库副作用</b>。
     *
     * @param body 原始 JSON 对象；null 或空对象表示"没有要改的字段"（合法 no-op）
     */
    public static ProfilePatchRequest from(Map<String, Object> body) {
        ProfilePatchRequest req = new ProfilePatchRequest();
        if (body == null || body.isEmpty()) {
            return req;
        }

        // 1) 先做键白名单：任何越权字段都直接拒绝，不做静默忽略——
        //    静默忽略会让调用方误以为改成功了，反而掩盖越权尝试。
        List<String> unknown = body.keySet().stream()
                .filter(key -> !ALLOWED_KEYS.contains(key))
                .sorted()
                .toList();
        if (!unknown.isEmpty()) {
            throw BizException.invalidParam("不支持修改字段：" + String.join(", ", unknown));
        }

        // 2) 逐字段：containsKey 区分"未传"与"传 null"
        if (body.containsKey("nickname")) {
            req.nicknamePresent = true;
            req.nickname = requireNickname(body.get("nickname"));
        }
        if (body.containsKey("avatarUrl")) {
            req.avatarUrlPresent = true;
            req.avatarUrl = requireAvatarUrl(body.get("avatarUrl"));
        }
        if (body.containsKey("gender")) {
            req.genderPresent = true;
            req.gender = requireGender(body.get("gender"));
        }
        if (body.containsKey("region")) {
            req.regionPresent = true;
            req.region = requireRegion(body.get("region"));
        }
        if (body.containsKey("birthday")) {
            req.birthdayPresent = true;
            req.birthday = parseBirthday(body.get("birthday"));
        }
        if (body.containsKey("bio")) {
            req.bioPresent = true;
            req.bio = requireBio(body.get("bio"));
        }
        return req;
    }

    // ------------------------------------------------------------------ 字段校验

    /** 昵称：不接受 null，去首尾空白后非空，最长 12 个字符（按码点计数）。 */
    private static String requireNickname(Object value) {
        if (!(value instanceof String raw)) {
            throw BizException.invalidParam("昵称不能为空");
        }
        String nickname = raw.trim();
        if (nickname.isEmpty()) {
            throw BizException.invalidParam("昵称不能为空");
        }
        if (charCount(nickname) > NICKNAME_MAX_CHARS) {
            throw BizException.invalidParam("昵称最长 " + NICKNAME_MAX_CHARS + " 个字符");
        }
        return nickname;
    }

    /**
     * 头像：空串（清空）或完整的 http/https 地址。
     *
     * <p>拒绝本地临时路径（如 {@code wxfile://} / {@code /tmp/x.png}）：
     * 那是小程序 chooseMedia 的临时文件，落库既无法跨设备访问，也会成为无效数据；
     * 本接口不承担文件上传（P1 无存储服务）。
     */
    private static String requireAvatarUrl(Object value) {
        if (!(value instanceof String raw)) {
            throw BizException.invalidParam("头像地址只支持字符串");
        }
        String url = raw.trim();
        if (url.isEmpty()) {
            return "";
        }
        if (charCount(url) > AVATAR_URL_MAX_CHARS) {
            throw BizException.invalidParam("头像地址最长 " + AVATAR_URL_MAX_CHARS + " 个字符");
        }
        URI uri;
        try {
            uri = URI.create(url);
        } catch (IllegalArgumentException e) {
            throw BizException.invalidParam("头像地址不合法，只支持 http/https 完整地址或留空");
        }
        String scheme = uri.getScheme();
        boolean httpLike = scheme != null
                && ("http".equalsIgnoreCase(scheme) || "https".equalsIgnoreCase(scheme));
        if (!httpLike || uri.getHost() == null || uri.getHost().isBlank()) {
            throw BizException.invalidParam("头像地址不合法，只支持 http/https 完整地址或留空");
        }
        return url;
    }

    private static String requireGender(Object value) {
        if (!(value instanceof String raw)) {
            throw BizException.invalidParam("性别只能是：男、女、保密");
        }
        String gender = raw.trim();
        if (!GENDERS.contains(gender)) {
            throw BizException.invalidParam("性别只能是：男、女、保密");
        }
        return gender;
    }

    /**
     * 地区：只接受 {@code []} 或长度恰为 3 的数组（省、市、区）。
     *
     * <p>拒绝"部分填写"（长度 1/2/4+）：三列语义是绑定的，允许部分填写会让
     * {@code region[]} 与三列之间出现无法回读的状态（比如有省无市）。
     */
    private static List<String> requireRegion(Object value) {
        if (!(value instanceof List<?> list)) {
            throw BizException.invalidParam("地区格式不正确，应为 [] 或 [省, 市, 区]");
        }
        if (list.isEmpty()) {
            return List.of();
        }
        if (list.size() != 3) {
            throw BizException.invalidParam("地区格式不正确，应为 [] 或 [省, 市, 区] 三项");
        }
        List<String> parts = new ArrayList<>(3);
        for (Object item : list) {
            if (!(item instanceof String raw)) {
                throw BizException.invalidParam("地区名称必须是字符串");
            }
            String part = raw.trim();
            if (charCount(part) > REGION_PART_MAX_CHARS) {
                throw BizException.invalidParam("地区名称最长 " + REGION_PART_MAX_CHARS + " 个字符");
            }
            parts.add(part);
        }
        return List.copyOf(parts);
    }

    /** 生日：空串或 null 表示清空；其余必须是真实存在的 YYYY-MM-DD（严格解析，拒绝 2 月 30 日）。 */
    private static LocalDate parseBirthday(Object value) {
        if (value == null) {
            return null;
        }
        if (!(value instanceof String raw)) {
            throw BizException.invalidParam("生日格式应为 YYYY-MM-DD");
        }
        String text = raw.trim();
        if (text.isEmpty()) {
            return null;
        }
        try {
            return LocalDate.parse(text, DATE_FORMAT);
        } catch (DateTimeParseException e) {
            throw BizException.invalidParam("生日格式应为 YYYY-MM-DD");
        }
    }

    /** 签名：允许空串（清空），最长 255 个字符；不接受 null 与其它类型。 */
    private static String requireBio(Object value) {
        if (!(value instanceof String raw)) {
            throw BizException.invalidParam("签名只支持字符串，可用空字符串清空");
        }
        String bio = raw.trim();
        if (charCount(bio) > BIO_MAX_CHARS) {
            throw BizException.invalidParam("签名最长 " + BIO_MAX_CHARS + " 个字符");
        }
        return bio;
    }

    /** 按 Unicode 码点计数：避免 emoji（代理对）被算成 2 个字符而误判超长。 */
    private static int charCount(String text) {
        return text.codePointCount(0, text.length());
    }

    // ------------------------------------------------------------------ 取值

    public boolean isNicknamePresent() {
        return nicknamePresent;
    }

    public String getNickname() {
        return nickname;
    }

    public boolean isAvatarUrlPresent() {
        return avatarUrlPresent;
    }

    public String getAvatarUrl() {
        return avatarUrl;
    }

    public boolean isGenderPresent() {
        return genderPresent;
    }

    public String getGender() {
        return gender;
    }

    public boolean isRegionPresent() {
        return regionPresent;
    }

    public List<String> getRegion() {
        return region;
    }

    public boolean isBirthdayPresent() {
        return birthdayPresent;
    }

    public LocalDate getBirthday() {
        return birthday;
    }

    public boolean isBioPresent() {
        return bioPresent;
    }

    public String getBio() {
        return bio;
    }

    /** 是否有任何需要写 user_profile 的字段。 */
    public boolean hasProfileChanges() {
        return genderPresent || regionPresent || birthdayPresent || bioPresent;
    }

    /** 是否有任何需要写 user_account 的字段。 */
    public boolean hasAccountChanges() {
        return nicknamePresent || avatarUrlPresent;
    }
}
