package com.zhichi.zhichibackend.module.shop.service;

import com.zhichi.zhichibackend.common.auth.ShopGuard;
import com.zhichi.zhichibackend.common.exception.BizException;
import com.zhichi.zhichibackend.module.media.service.MediaKeyRules;
import com.zhichi.zhichibackend.module.media.service.MediaService;
import com.zhichi.zhichibackend.module.media.service.MediaUrlResolver;
import com.zhichi.zhichibackend.module.shop.mapper.ShopWriteMapper;
import com.zhichi.zhichibackend.module.shop.vo.ShopProfileVO;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Year;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 店铺资料与形象（P1）。
 *
 * <p><b>读</b>：
 * <ul>
 *   <li>{@link #publicProfile(String)}：公开形象，口径与 {@code GET /shops/{sid}} 一致（active + 非测试店）；</li>
 *   <li>{@link #memberProfile(String)}：管理端读自己的店，允许 is_test（店主必须能管理测试店），需成员身份。</li>
 * </ul>
 *
 * <p><b>写</b>：两个接口严格分工，避免 P2 的 {@code PATCH /products/{id}} 与装修同路径再次冲突：
 * <ul>
 *   <li>{@code PATCH /shops/{sid}}：基础资料，白名单 {@code shopName/intro/city/foundedYear}；
 *       出现 {@code status} / {@code level_code} / {@code owner_user_id} 等一律 400（显式拒绝，不静默忽略）；</li>
 *   <li>{@code PATCH /shops/{sid}/profile}：装修，白名单 {@code avatar/cover/video/introImgs}，
 *       只接受本地上传的媒体 key（历史外链仅在"原值不变"时容忍）。</li>
 * </ul>
 *
 * <p><b>为什么写接口不返回 204</b>：前端保存后要立刻刷新页面，返回合并后的完整资料可以省一次读请求，
 * 也避免"保存成功但读到旧值"的窗口。
 */
@Service
public class ShopProfileService {

    private static final Logger log = LoggerFactory.getLogger(ShopProfileService.class);

    private static final String TYPE_AVATAR = "avatar";
    private static final String TYPE_COVER = "cover";
    private static final String TYPE_VIDEO = "video";
    private static final String TYPE_INTRO = "intro";

    private static final int MAX_INTRO_IMAGES = 9;
    private static final int MAX_VIDEO_SECONDS = 15;
    private static final int MAX_NAME_LENGTH = 64;
    private static final int MAX_CITY_LENGTH = 32;
    private static final int MAX_INTRO_LENGTH = 2000;
    /** 创立年份的合理下限：不早于 1900（早于此时基本可判定为误填）。 */
    private static final int MIN_FOUNDED_YEAR = 1900;

    private static final Set<String> BASIC_FIELDS =
            Set.of("shopName", "name", "intro", "city", "foundedYear");
    private static final Set<String> PROFILE_FIELDS =
            Set.of("avatar", "cover", "video", "introImgs");

    private final ShopWriteMapper mapper;
    private final ShopGuard shopGuard;
    private final MediaService mediaService;
    private final MediaUrlResolver urlResolver;

    public ShopProfileService(ShopWriteMapper mapper,
                              ShopGuard shopGuard,
                              MediaService mediaService,
                              MediaUrlResolver urlResolver) {
        this.mapper = mapper;
        this.shopGuard = shopGuard;
        this.mediaService = mediaService;
        this.urlResolver = urlResolver;
    }

    /* ============================================================
     * 1. 读
     * ============================================================ */

    public ShopProfileVO publicProfile(String sid) {
        Long shopId = resolveId(sid);
        if (shopId == null) {
            throw BizException.notFound("店铺");
        }
        ShopWriteMapper.BasicRow row = mapper.selectPublicBasic(shopId);
        if (row == null) {
            // 非 active / 测试店 / 不存在，统一 404：不确认"这家店存在但不可见"
            throw BizException.notFound("店铺");
        }
        return assemble(row, null);
    }

    public ShopProfileVO memberProfile(String sid) {
        Long shopId = resolveId(sid);
        if (shopId == null) {
            throw BizException.notFound("店铺");
        }
        ShopWriteMapper.BasicRow row = mapper.selectBasic(shopId);
        if (row == null) {
            throw BizException.notFound("店铺");
        }
        String role = shopGuard.requireMemberRole(shopId);
        return assemble(row, role);
    }

    private ShopProfileVO assemble(ShopWriteMapper.BasicRow row, String memberRole) {
        List<ShopWriteMapper.MediaRow> media = mapper.selectMedia(row.getId());
        ShopProfileVO vo = new ShopProfileVO();
        vo.setSid(row.getShopNo());
        vo.setShopId(row.getId());
        vo.setShopName(nullToEmpty(row.getName()));
        vo.setIntro(nullToEmpty(row.getIntro()));
        vo.setCity(nullToEmpty(row.getCity()));
        vo.setFoundedYear(row.getFoundedYear());
        vo.setMemberRole(memberRole);

        vo.setAvatar(ShopProfileVO.MediaRef.of("", ""));
        vo.setCover(ShopProfileVO.MediaRef.of("", ""));
        List<ShopProfileVO.MediaRef> intro = new ArrayList<>();
        ShopProfileVO.VideoRef video = new ShopProfileVO.VideoRef();
        video.setKey("");
        video.setUrl("");
        video.setPosterKey("");
        video.setPosterUrl("");
        video.setDurationSeconds(0);

        for (ShopWriteMapper.MediaRow m : media) {
            String type = m.getMediaType() == null ? "" : m.getMediaType();
            switch (type) {
                case TYPE_AVATAR -> vo.setAvatar(toRef(m.getObjectKey()));
                case TYPE_COVER -> vo.setCover(toRef(m.getObjectKey()));
                case TYPE_INTRO -> intro.add(toRef(m.getObjectKey()));
                case TYPE_VIDEO -> {
                    if (video.getKey().isEmpty()) {
                        video.setKey(nullToEmpty(m.getObjectKey()));
                        video.setUrl(urlResolver.toUrl(m.getObjectKey()));
                        video.setPosterKey(nullToEmpty(m.getPosterKey()));
                        video.setPosterUrl(urlResolver.toUrl(m.getPosterKey()));
                        int seconds = m.getDurationSeconds() == null ? 0 : m.getDurationSeconds();
                        video.setDurationSeconds(seconds);
                        video.setDuration(seconds > 0
                                ? String.format("%02d:%02d", seconds / 60, seconds % 60) : "");
                    }
                }
                default -> {
                    // 未知类型忽略：库里可能有后续版本新增的类型，前端旧版本不认识不应报错
                }
            }
        }
        vo.setVideo(video);
        vo.setIntroImgs(intro);
        return vo;
    }

    private ShopProfileVO.MediaRef toRef(String key) {
        return ShopProfileVO.MediaRef.of(key, urlResolver.toUrl(key));
    }

    /* ============================================================
     * 2. 写：基础资料
     * ============================================================ */

    @Transactional
    public ShopProfileVO updateBasic(String sid, Map<String, Object> body) {
        Long shopId = resolveId(sid);
        if (shopId == null) {
            throw BizException.notFound("店铺");
        }
        ShopWriteMapper.BasicRow row = mapper.selectBasic(shopId);
        if (row == null) {
            throw BizException.notFound("店铺");
        }
        String role = shopGuard.requireMemberRole(shopId);

        Map<String, Object> payload = body == null ? Map.of() : body;
        rejectUnknown(payload, BASIC_FIELDS, "基础资料");
        if (payload.isEmpty()) {
            throw BizException.invalidParam("没有需要更新的字段");
        }

        String name = null;
        if (payload.containsKey("shopName") || payload.containsKey("name")) {
            Object raw = payload.containsKey("shopName") ? payload.get("shopName") : payload.get("name");
            name = requireText(raw, "店铺名称", MAX_NAME_LENGTH);
            if (name.isBlank()) {
                throw BizException.invalidParam("店铺名称不能为空");
            }
        }
        String intro = null;
        if (payload.containsKey("intro")) {
            Object raw = payload.get("intro");
            intro = raw == null ? "" : text(raw);
            if (intro.length() > MAX_INTRO_LENGTH) {
                throw BizException.invalidParam("店铺简介不能超过 " + MAX_INTRO_LENGTH + " 字");
            }
            intro = intro.trim();
        }
        String city = null;
        if (payload.containsKey("city")) {
            Object raw = payload.get("city");
            city = raw == null ? "" : text(raw).trim();
            if (city.length() > MAX_CITY_LENGTH) {
                throw BizException.invalidParam("所在城市不能超过 " + MAX_CITY_LENGTH + " 字");
            }
        }
        boolean foundedProvided = payload.containsKey("foundedYear");
        Integer foundedYear = null;
        if (foundedProvided) {
            foundedYear = parseYear(payload.get("foundedYear"));
        }

        int updated = mapper.updateBasic(shopId, name, intro, city, foundedYear, foundedProvided);
        if (updated == 0) {
            throw BizException.notFound("店铺");
        }
        log.info("店铺基础资料更新 userId 已认证 shopId={} fields={}", shopId, payload.keySet());
        return assemble(mapper.selectBasic(shopId), role);
    }

    /* ============================================================
     * 3. 写：装修（形象素材）
     * ============================================================ */

    @Transactional
    public ShopProfileVO updateProfile(String sid, Map<String, Object> body) {
        Long shopId = resolveId(sid);
        if (shopId == null) {
            throw BizException.notFound("店铺");
        }
        ShopWriteMapper.BasicRow row = mapper.selectBasic(shopId);
        if (row == null) {
            throw BizException.notFound("店铺");
        }
        String role = shopGuard.requireMemberRole(shopId);

        Map<String, Object> payload = body == null ? Map.of() : body;
        rejectUnknown(payload, PROFILE_FIELDS, "店铺装修");
        if (payload.isEmpty()) {
            throw BizException.invalidParam("没有需要更新的素材");
        }

        List<ShopWriteMapper.MediaRow> current = mapper.selectMedia(shopId);

        if (payload.containsKey("avatar")) {
            replaceSingle(shopId, TYPE_AVATAR, payload.get("avatar"), current);
        }
        if (payload.containsKey("cover")) {
            replaceSingle(shopId, TYPE_COVER, payload.get("cover"), current);
        }
        if (payload.containsKey("video")) {
            replaceVideo(shopId, payload.get("video"), current);
        }
        if (payload.containsKey("introImgs")) {
            replaceIntro(shopId, payload.get("introImgs"), current);
        }
        log.info("店铺装修更新 已认证 shopId={} fields={}", shopId, payload.keySet());
        return assemble(mapper.selectBasic(shopId), role);
    }

    /** avatar / cover：单槽位；空值表示删除该素材。 */
    private void replaceSingle(long shopId, String type, Object value, List<ShopWriteMapper.MediaRow> current) {
        String key = resolveBindableKey(shopId, type, value, current);
        mapper.deleteMediaByType(shopId, type);
        if (key == null || key.isEmpty()) {
            return;
        }
        ShopWriteMapper.MediaInsert insert = new ShopWriteMapper.MediaInsert();
        insert.setShopId(shopId);
        insert.setMediaType(type);
        insert.setObjectKey(key);
        insert.setPosterKey("");
        insert.setDurationSeconds(0);
        insert.setSortNo(0);
        mapper.insertMedia(insert);
    }

    private void replaceVideo(long shopId, Object value, List<ShopWriteMapper.MediaRow> current) {
        if (value == null) {
            mapper.deleteMediaByType(shopId, TYPE_VIDEO);
            return;
        }
        if (!(value instanceof Map<?, ?> raw)) {
            throw BizException.invalidParam("video 必须是对象或 null");
        }
        String key = resolveBindableKey(shopId, TYPE_VIDEO, raw.get("key") != null ? raw.get("key") : raw.get("url"),
                current);
        String posterRaw = firstString(raw.get("posterKey"), raw.get("poster"));
        String poster = posterRaw == null || posterRaw.isBlank()
                ? "" : resolveBindableKey(shopId, TYPE_VIDEO, posterRaw, current);
        int seconds = parseDuration(firstInteger(raw.get("durationSeconds"), raw.get("duration")));

        mapper.deleteMediaByType(shopId, TYPE_VIDEO);
        if (key == null || key.isEmpty()) {
            return;
        }
        ShopWriteMapper.MediaInsert insert = new ShopWriteMapper.MediaInsert();
        insert.setShopId(shopId);
        insert.setMediaType(TYPE_VIDEO);
        insert.setObjectKey(key);
        insert.setPosterKey(poster == null ? "" : poster);
        insert.setDurationSeconds(seconds);
        insert.setSortNo(0);
        mapper.insertMedia(insert);
    }

    @SuppressWarnings("unchecked")
    private void replaceIntro(long shopId, Object value, List<ShopWriteMapper.MediaRow> current) {
        if (value != null && !(value instanceof List<?>)) {
            throw BizException.invalidParam("introImgs 必须是数组");
        }
        List<?> list = value == null ? List.of() : (List<?>) value;
        if (list.size() > MAX_INTRO_IMAGES) {
            throw BizException.invalidParam("介绍图最多 " + MAX_INTRO_IMAGES + " 张");
        }
        List<String> keys = new ArrayList<>();
        for (Object item : list) {
            String key = resolveBindableKey(shopId, TYPE_INTRO, item, current);
            if (key != null && !key.isEmpty()) {
                keys.add(key);
            }
        }
        mapper.deleteMediaByType(shopId, TYPE_INTRO);
        int sort = 0;
        for (String key : keys) {
            ShopWriteMapper.MediaInsert insert = new ShopWriteMapper.MediaInsert();
            insert.setShopId(shopId);
            insert.setMediaType(TYPE_INTRO);
            insert.setObjectKey(key);
            insert.setPosterKey("");
            insert.setDurationSeconds(0);
            insert.setSortNo(sort++);
            mapper.insertMedia(insert);
        }
    }

    /**
     * 把请求里的一个媒体值解析成可入库的 key。
     *
     * <p>三种情况：
     * <ol>
     *   <li>空 → 返回 {@code ""}（表示清空该槽位）；</li>
     *   <li>完整外链：<b>仅当</b>与库里该槽位当前值相同时放行（历史数据"没改动"就能保存其它字段），
     *       否则 400——不允许通过装修接口注入任意 URL；</li>
     *   <li>相对 key：必须已登记、未删除、属于本店或本人上传，否则 400。</li>
     * </ol>
     */
    private String resolveBindableKey(long shopId, String type, Object value, List<ShopWriteMapper.MediaRow> current) {
        String raw = value instanceof Map<?, ?> map
                ? firstString(map.get("key"), map.get("url"))
                : (value == null ? null : text(value));
        if (raw == null || raw.isBlank()) {
            return "";
        }
        String key = raw.trim();
        if (MediaKeyRules.isExternalUrl(key) || MediaKeyRules.isRootRelative(key)) {
            if (sameAsCurrent(type, key, current)) {
                return key;
            }
            throw BizException.invalidParam("装修只接受本地上传的媒体 key，请重新上传");
        }
        mediaService.requireBindable(List.of(key), shopId);
        return key;
    }

    private boolean sameAsCurrent(String type, String value, List<ShopWriteMapper.MediaRow> current) {
        for (ShopWriteMapper.MediaRow m : current) {
            if (type.equals(m.getMediaType()) && value.equals(m.getObjectKey())) {
                return true;
            }
        }
        return false;
    }

    /* ============================================================
     * 4. 工具
     * ============================================================ */

    private Long resolveId(String sid) {
        String key = sid == null ? null : sid.trim();
        if (key == null || key.isEmpty()) {
            return null;
        }
        if (key.matches("\\d+")) {
            Long byId = mapper.selectIdById(Long.parseLong(key));
            if (byId != null) {
                return byId;
            }
        }
        return mapper.selectIdByNo(key);
    }

    private static void rejectUnknown(Map<String, Object> payload, Set<String> allowed, String what) {
        Set<String> unknown = new LinkedHashSet<>(payload.keySet());
        unknown.removeAll(allowed);
        if (!unknown.isEmpty()) {
            List<String> sorted = unknown.stream().sorted(Comparator.naturalOrder()).toList();
            throw BizException.invalidParam(what + "不支持字段：" + String.join(",", sorted));
        }
    }

    private static String requireText(Object raw, String field, int maxLength) {
        if (raw == null) {
            throw BizException.invalidParam(field + "不能为空");
        }
        String value = text(raw).trim();
        if (value.length() > maxLength) {
            throw BizException.invalidParam(field + "不能超过 " + maxLength + " 字");
        }
        return value;
    }

    private static String text(Object raw) {
        if (raw instanceof String s) {
            return s;
        }
        if (raw instanceof Number n) {
            return String.valueOf(n);
        }
        throw BizException.invalidParam("字段类型不正确");
    }

    private static Integer parseYear(Object raw) {
        if (raw == null) {
            return null;
        }
        int year;
        if (raw instanceof Number n) {
            year = n.intValue();
        } else {
            String s = text(raw).trim();
            if (s.isEmpty()) {
                return null;
            }
            try {
                year = Integer.parseInt(s);
            } catch (NumberFormatException e) {
                throw BizException.invalidParam("创立年份必须是数字");
            }
        }
        int max = Year.now().getValue();
        if (year < MIN_FOUNDED_YEAR || year > max) {
            throw BizException.invalidParam("创立年份需在 " + MIN_FOUNDED_YEAR + "~" + max + " 之间");
        }
        return year;
    }

    private static int parseDuration(Integer seconds) {
        if (seconds == null || seconds <= 0) {
            return 0;
        }
        if (seconds > MAX_VIDEO_SECONDS) {
            throw BizException.invalidParam("店铺视频请控制在 " + MAX_VIDEO_SECONDS + " 秒内");
        }
        return seconds;
    }

    private static Integer firstInteger(Object a, Object b) {
        Object v = a != null ? a : b;
        if (v == null) {
            return null;
        }
        if (v instanceof Number n) {
            return n.intValue();
        }
        String s = text(v).trim();
        if (s.isEmpty()) {
            return null;
        }
        // 兼容前端 "00:12" 形式的时长
        if (s.contains(":")) {
            String[] parts = s.split(":");
            try {
                int min = Integer.parseInt(parts[0]);
                int sec = Integer.parseInt(parts[1]);
                return min * 60 + sec;
            } catch (RuntimeException e) {
                throw BizException.invalidParam("视频时长格式不正确");
            }
        }
        try {
            return Integer.parseInt(s);
        } catch (NumberFormatException e) {
            throw BizException.invalidParam("视频时长格式不正确");
        }
    }

    private static String firstString(Object a, Object b) {
        Object v = a != null ? a : b;
        return v == null ? null : text(v);
    }

    private static String nullToEmpty(String v) {
        return v == null ? "" : v;
    }
}
