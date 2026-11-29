package com.zhichi.zhichibackend.module.shop.service;

import com.zhichi.zhichibackend.common.auth.Identity;
import com.zhichi.zhichibackend.common.auth.ShopGuard;
import com.zhichi.zhichibackend.common.exception.BizException;
import com.zhichi.zhichibackend.common.exception.ErrorCode;
import com.zhichi.zhichibackend.config.MediaProperties;
import com.zhichi.zhichibackend.module.media.mapper.MediaObjectMapper;
import com.zhichi.zhichibackend.module.media.service.FileStorageService;
import com.zhichi.zhichibackend.module.media.service.MediaService;
import com.zhichi.zhichibackend.module.media.service.MediaUrlResolver;
import com.zhichi.zhichibackend.module.shop.mapper.ShopMemberMapper;
import com.zhichi.zhichibackend.module.shop.mapper.ShopWriteMapper;
import com.zhichi.zhichibackend.module.shop.vo.ShopProfileVO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * {@link ShopProfileService} 单测（P1 / L2，8 条）。
 *
 * <p>重点不是"能存进去"，而是四条边界：
 * <ol>
 *   <li>基础资料只认白名单字段（{@code status}/{@code level_code} 必须 400，不能静默忽略）；</li>
 *   <li>装修只认本地上传的 key（历史外链仅在"原值不变"时放行）；</li>
 *   <li>非成员写/读管理端资料一律 404；</li>
 *   <li>公开资料看不到测试店与非 active 店。</li>
 * </ol>
 */
class ShopProfileServiceTest {

    private static final long ME = 118L;
    private static final long SHOP = 19L;
    private static final String SID = "S-DEV-01";
    private static final String LEGACY_COVER = "https://images.unsplash.com/photo-1?w=800";

    private static final byte[] JPEG = {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE0,
            0x00, 0x10, 0x4A, 0x46, 0x49, 0x46, 0x00, 0x01, 0x01, 0x00, 0x00, 0x01};

    private StubShopWriteMapper shopMapper;
    private StubMediaMapper mediaMapper;
    private StubMemberMapper memberMapper;
    private StubIdentity identity;
    private MediaService mediaService;
    private ShopProfileService service;

    @BeforeEach
    void setUp() {
        MediaProperties properties = new MediaProperties();
        mediaMapper = new StubMediaMapper();
        memberMapper = new StubMemberMapper();
        identity = new StubIdentity();
        shopMapper = new StubShopWriteMapper();
        shopMapper.put(SHOP, SID, "执瓷测试店", "active", true, 2010);

        ShopGuard guard = new ShopGuard(identity, memberMapper);
        mediaService = new MediaService(properties, new StubStorage(), mediaMapper,
                new MediaUrlResolver(properties), identity, guard);
        service = new ShopProfileService(shopMapper, guard, mediaService, new MediaUrlResolver(properties));
        memberMapper.membership(SHOP, "owner");
    }

    @Test
    @DisplayName("① 基础资料白名单：传 status / level_code → 400，且不落库")
    void rejectsPlatformFields() {
        BizException e = assertThrows(BizException.class,
                () -> service.updateBasic(SID, Map.of("status", "closed")));
        assertThat(e.getErrorCode()).isEqualTo(ErrorCode.INVALID_PARAM);
        assertThat(e.getMessage()).contains("status");
        assertThat(shopMapper.basic(SHOP).getStatus()).isEqualTo("active");

        assertThrows(BizException.class, () -> service.updateBasic(SID, Map.of("level_code", "master")));
    }

    @Test
    @DisplayName("② 名称为空 / 超长 → 400")
    void validatesName() {
        assertThrows(BizException.class, () -> service.updateBasic(SID, Map.of("shopName", "   ")));
        assertThrows(BizException.class, () -> service.updateBasic(SID, Map.of("shopName", "x".repeat(65))));
    }

    @Test
    @DisplayName("③ 创立年份越界 → 400；合法年份可写入")
    void validatesFoundedYear() {
        assertThrows(BizException.class, () -> service.updateBasic(SID, Map.of("foundedYear", 1800)));
        assertThrows(BizException.class, () -> service.updateBasic(SID, Map.of("foundedYear", 3000)));

        service.updateBasic(SID, Map.of("foundedYear", 1998));
        assertThat(shopMapper.basic(SHOP).getFoundedYear()).isEqualTo(1998);

        // 显式传 null = 清空（与"不传"区分；Map.of 不允许 null，故用 HashMap）
        Map<String, Object> clearYear = new HashMap<>();
        clearYear.put("foundedYear", null);
        service.updateBasic(SID, clearYear);
        assertThat(shopMapper.basic(SHOP).getFoundedYear()).isNull();
    }

    @Test
    @DisplayName("④ 基础资料更新成功：返回合并后的资料（名称/城市/简介）")
    void updatesBasic() {
        ShopProfileVO vo = service.updateBasic(SID, Map.of(
                "shopName", "景泰天青窑", "city", "江西·景德镇", "intro", "手作青花"));
        assertThat(vo.getShopName()).isEqualTo("景泰天青窑");
        assertThat(vo.getCity()).isEqualTo("江西·景德镇");
        assertThat(vo.getIntro()).isEqualTo("手作青花");
        assertThat(vo.getMemberRole()).isEqualTo("owner");
    }

    @Test
    @DisplayName("⑤ 非成员：管理端读/写都是 404（不是 403）")
    void nonMemberGets404() {
        memberMapper.clear();
        assertThat(assertThrows(BizException.class, () -> service.memberProfile(SID)).getErrorCode())
                .isEqualTo(ErrorCode.NOT_FOUND);
        assertThat(assertThrows(BizException.class,
                () -> service.updateBasic(SID, Map.of("shopName", "别人的店"))).getErrorCode())
                .isEqualTo(ErrorCode.NOT_FOUND);
        assertThat(assertThrows(BizException.class,
                () -> service.updateProfile(SID, Map.of("cover", ""))).getErrorCode())
                .isEqualTo(ErrorCode.NOT_FOUND);
    }

    @Test
    @DisplayName("⑥ 装修拒绝注入任意外链（与当前值不同的 https 地址）")
    void rejectsArbitraryExternalUrl() {
        BizException e = assertThrows(BizException.class,
                () -> service.updateProfile(SID, Map.of("cover", "https://evil.example.com/a.jpg")));
        assertThat(e.getErrorCode()).isEqualTo(ErrorCode.INVALID_PARAM);
        assertThat(shopMapper.media(SHOP)).extracting(ShopWriteMapper.MediaRow::getObjectKey)
                .containsExactly(LEGACY_COVER);
    }

    @Test
    @DisplayName("⑦ 历史外链原值可原样保存；本地新 key 正常替换（key 与 url 分离）")
    void legacyUrlKeptWhenUnchanged() {
        // 前端"只改了介绍图"，cover 仍回传历史外链 → 必须允许
        String localKey = upload("intro.jpg");
        ShopProfileVO vo = service.updateProfile(SID, Map.of(
                "cover", LEGACY_COVER,
                "introImgs", List.of(localKey)));

        assertThat(vo.getCover().getKey()).isEqualTo(LEGACY_COVER);
        assertThat(vo.getCover().getUrl()).isEqualTo(LEGACY_COVER);   // 外链不改写成站内地址
        assertThat(vo.getIntroImgs()).hasSize(1);
        assertThat(vo.getIntroImgs().get(0).getKey()).isEqualTo(localKey);
        assertThat(vo.getIntroImgs().get(0).getUrl()).isEqualTo("/api/v1/media/" + localKey);
    }

    @Test
    @DisplayName("⑧ 公开资料：测试店/非 active 店一律 404；正常店可读")
    void publicProfileRespectsVisibility() {
        // 测试店（is_test=1）：公开读 404，管理端读 200（店主可预览自己的测试店）
        assertThat(assertThrows(BizException.class, () -> service.publicProfile(SID)).getErrorCode())
                .isEqualTo(ErrorCode.NOT_FOUND);
        assertThat(service.memberProfile(SID).getSid()).isEqualTo(SID);

        // 正常店：公开可读
        shopMapper.put(30L, "S30", "公开店", "active", false, 2015);
        assertThat(service.publicProfile("S30").getShopName()).isEqualTo("公开店");

        // 暂停营业：公开读 404
        shopMapper.put(31L, "S31", "暂停店", "suspended", false, 2015);
        assertThat(assertThrows(BizException.class, () -> service.publicProfile("S31")).getErrorCode())
                .isEqualTo(ErrorCode.NOT_FOUND);
    }

    /* ---------------- 工具 ---------------- */

    private String upload(String name) {
        MockMultipartFile file = new MockMultipartFile("file", name, "image/jpeg", JPEG);
        return mediaService.upload(file, MediaService.SCOPE_SHOP, SHOP).getObjectKey();
    }

    /* ---------------- 桩 ---------------- */

    private static class StubIdentity implements Identity {
        @Override public long id() { return ME; }
        @Override public String userNo() { return "T100002"; }
        @Override public List<String> roles() { return List.of("artisan", "customer"); }
        @Override public boolean hasRole(String role) { return "artisan".equalsIgnoreCase(role); }
        @Override public String jti() { return "jti-stub"; }
    }

    private static class StubMemberMapper implements ShopMemberMapper {
        private final Map<Long, MemberRow> memberships = new HashMap<>();

        void membership(long shopId, String role) {
            MemberRow row = new MemberRow();
            row.setMemberRole(role);
            row.setMemberStatus("active");
            row.setShopStatus("active");
            memberships.put(shopId, row);
        }

        void clear() {
            memberships.clear();
        }

        @Override public List<Long> selectShopIdsByUserId(long userId) {
            return new ArrayList<>(memberships.keySet());
        }
        @Override public MemberRow selectMembership(long shopId, long userId) { return memberships.get(shopId); }
        @Override public Long selectProductShopId(long productId) { return null; }
        @Override public int insertOwner(long shopId, long userId) { return 1; }
    }

    private static class StubStorage implements FileStorageService {
        final Map<String, byte[]> files = new LinkedHashMap<>();

        @Override public String storageType() { return "local"; }

        @Override public void store(String objectKey, InputStream in, long sizeBytes) throws IOException {
            files.put(objectKey, in.readAllBytes());
        }

        @Override public StoredFile load(String objectKey) {
            byte[] content = files.get(objectKey);
            return content == null ? null : new StoredFile(new ByteArrayInputStream(content), content.length);
        }

        @Override public boolean delete(String objectKey) { return files.remove(objectKey) != null; }

        @Override public boolean available() { return true; }
    }

    private static class StubMediaMapper implements MediaObjectMapper {
        final Map<String, MediaObjectRow> rows = new LinkedHashMap<>();
        private long seq = 1;

        @Override public int insert(MediaObjectRow row) {
            row.setId(seq++);
            row.setCreatedAt(LocalDateTime.now());
            rows.put(row.getObjectKey(), row);
            return 1;
        }

        @Override public MediaObjectRow selectByKey(String objectKey) {
            MediaObjectRow row = rows.get(objectKey);
            return row == null || row.getDeletedAt() != null ? null : row;
        }

        @Override public List<MediaObjectRow> selectByKeys(Collection<String> keys) {
            List<MediaObjectRow> out = new ArrayList<>();
            for (String key : keys) {
                MediaObjectRow row = selectByKey(key);
                if (row != null) {
                    out.add(row);
                }
            }
            return out;
        }

        @Override public int softDelete(long id, LocalDateTime at) {
            rows.values().stream().filter(r -> r.getId() == id).forEach(r -> r.setDeletedAt(at));
            return 1;
        }
    }

    private static class StubShopWriteMapper implements ShopWriteMapper {
        private final Map<Long, BasicRow> shops = new LinkedHashMap<>();
        private final Map<Long, List<MediaRow>> media = new LinkedHashMap<>();
        private long mediaSeq = 1;

        void put(long id, String no, String name, String status, boolean isTest, Integer foundedYear) {
            BasicRow row = new BasicRow();
            row.setId(id);
            row.setShopNo(no);
            row.setName(name);
            row.setIntro("");
            row.setCity("");
            row.setStatus(status);
            row.setIsTest(isTest);
            row.setFoundedYear(foundedYear);
            shops.put(id, row);
            if (id == SHOP) {
                MediaRow cover = new MediaRow();
                cover.setId(mediaSeq++);
                cover.setMediaType("cover");
                cover.setObjectKey(LEGACY_COVER);
                cover.setPosterKey("");
                cover.setDurationSeconds(0);
                cover.setSortNo(0);
                media.computeIfAbsent(SHOP, k -> new ArrayList<>()).add(cover);
            }
        }

        BasicRow basic(long id) {
            return shops.get(id);
        }

        List<MediaRow> media(long id) {
            return media.getOrDefault(id, List.of());
        }

        @Override public Long selectIdByNo(String shopNo) {
            return shops.values().stream().filter(r -> shopNo.equals(r.getShopNo()))
                    .map(BasicRow::getId).findFirst().orElse(null);
        }

        @Override public Long selectIdById(long id) {
            return shops.containsKey(id) ? id : null;
        }

        @Override public BasicRow selectBasic(long shopId) {
            return shops.get(shopId);
        }

        @Override public BasicRow selectPublicBasic(long shopId) {
            BasicRow row = shops.get(shopId);
            if (row == null || !"active".equals(row.getStatus()) || Boolean.TRUE.equals(row.getIsTest())) {
                return null;
            }
            return row;
        }

        @Override public List<MediaRow> selectMedia(long shopId) {
            return media.getOrDefault(shopId, List.of());
        }

        @Override public int updateBasic(long shopId, String name, String intro, String city,
                                          Integer foundedYear, boolean foundedYearProvided) {
            BasicRow row = shops.get(shopId);
            if (row == null) {
                return 0;
            }
            if (name != null) row.setName(name);
            if (intro != null) row.setIntro(intro);
            if (city != null) row.setCity(city);
            if (foundedYearProvided) row.setFoundedYear(foundedYear);
            return 1;
        }

        @Override public int deleteMediaByType(long shopId, String mediaType) {
            List<MediaRow> list = media.get(shopId);
            if (list == null) {
                return 0;
            }
            int before = list.size();
            list.removeIf(m -> mediaType.equals(m.getMediaType()));
            return before - list.size();
        }

        @Override public int insertMedia(MediaInsert row) {
            MediaRow m = new MediaRow();
            m.setId(mediaSeq++);
            m.setMediaType(row.getMediaType());
            m.setObjectKey(row.getObjectKey());
            m.setPosterKey(row.getPosterKey() == null ? "" : row.getPosterKey());
            m.setDurationSeconds(row.getDurationSeconds());
            m.setSortNo(row.getSortNo());
            media.computeIfAbsent(row.getShopId(), k -> new ArrayList<>()).add(m);
            return 1;
        }
    }
}
