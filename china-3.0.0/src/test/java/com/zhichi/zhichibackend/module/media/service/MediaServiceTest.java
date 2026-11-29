package com.zhichi.zhichibackend.module.media.service;

import com.zhichi.zhichibackend.common.auth.Identity;
import com.zhichi.zhichibackend.common.auth.ShopGuard;
import com.zhichi.zhichibackend.common.exception.BizException;
import com.zhichi.zhichibackend.common.exception.ErrorCode;
import com.zhichi.zhichibackend.config.MediaProperties;
import com.zhichi.zhichibackend.module.media.dto.MediaVO;
import com.zhichi.zhichibackend.module.media.mapper.MediaObjectMapper;
import com.zhichi.zhichibackend.module.shop.mapper.ShopMemberMapper;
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
 * {@link MediaService} 单测（P1 / L2，8 条）。
 *
 * <p>不启动 Spring、不连库、不落真实磁盘：存储与 Mapper 都是内存桩。
 * 目的是把"类型/大小/归属/权限"四条判定固化，避免后续为了联调方便放宽其中任何一条。
 */
class MediaServiceTest {

    private static final long ME = 118L;
    private static final long SHOP = 19L;

    /** 最小 JPEG 头（FF D8 FF + 填充）。 */
    private static final byte[] JPEG = bytes(0xFF, 0xD8, 0xFF, 0xE0, 0x00, 0x10, 0x4A, 0x46,
            0x49, 0x46, 0x00, 0x01, 0x01, 0x00, 0x00, 0x01);
    /** 最小 PNG 头。 */
    private static final byte[] PNG = bytes(0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A,
            0x00, 0x00, 0x00, 0x0D, 0x49, 0x48, 0x44, 0x52);

    private MediaProperties properties;
    private StubStorage storage;
    private StubMediaMapper mapper;
    private StubIdentity identity;
    private StubMemberMapper memberMapper;
    private MediaService service;

    @BeforeEach
    void setUp() {
        properties = new MediaProperties();
        storage = new StubStorage();
        mapper = new StubMediaMapper();
        identity = new StubIdentity();
        memberMapper = new StubMemberMapper();
        ShopGuard guard = new ShopGuard(identity, memberMapper);
        service = new MediaService(properties, storage, mapper,
                new MediaUrlResolver(properties), identity, guard);
        memberMapper.membership(SHOP, "owner");
    }

    @Test
    @DisplayName("① 上传图片：objectKey 是相对 key（不以 / 或 http 开头），并登记归属")
    void uploadImageStoresRelativeKey() {
        MediaVO vo = service.upload(file("a.jpg", JPEG), MediaService.SCOPE_SHOP, SHOP);
        assertThat(vo.getObjectKey()).startsWith("shops/" + SHOP + "/");
        assertThat(vo.getObjectKey()).doesNotStartWith("/");
        assertThat(vo.getContentType()).isEqualTo("image/jpeg");
        assertThat(vo.getUrl()).isEqualTo("/api/v1/media/" + vo.getObjectKey());
        assertThat(vo.getShopId()).isEqualTo(SHOP);
        assertThat(storage.files).containsKey(vo.getObjectKey());
        assertThat(mapper.rows.get(vo.getObjectKey()).getOwnerUserId()).isEqualTo(ME);
    }

    @Test
    @DisplayName("② 类型按文件头判定，不信声明：png 内容 + .jpg 文件名仍识别为 png")
    void contentTypeComesFromMagicBytes() {
        MediaVO vo = service.upload(file("fake.jpg", PNG), MediaService.SCOPE_AVATAR, null);
        assertThat(vo.getContentType()).isEqualTo("image/png");
        assertThat(vo.getObjectKey()).endsWith(".png");
        assertThat(vo.getObjectKey()).startsWith("users/" + ME + "/");
    }

    @Test
    @DisplayName("③ 大小超限：400，且未落盘、未登记")
    void rejectsOversize() {
        properties.getImage().setMaxBytes(8);
        BizException e = assertThrows(BizException.class,
                () -> service.upload(file("a.jpg", JPEG), MediaService.SCOPE_AVATAR, null));
        assertThat(e.getErrorCode()).isEqualTo(ErrorCode.INVALID_PARAM);
        assertThat(storage.files).isEmpty();
        assertThat(mapper.rows).isEmpty();
    }

    @Test
    @DisplayName("④ 未知格式（纯文本）：400")
    void rejectsUnknownType() {
        BizException e = assertThrows(BizException.class,
                () -> service.upload(file("a.txt", "hello world!!!".getBytes()), MediaService.SCOPE_AVATAR, null));
        assertThat(e.getErrorCode()).isEqualTo(ErrorCode.INVALID_PARAM);
    }

    @Test
    @DisplayName("⑤ 店铺素材缺 shopId：400；非成员：404")
    void shopScopeRequiresMembership() {
        BizException noShop = assertThrows(BizException.class,
                () -> service.upload(file("a.jpg", JPEG), MediaService.SCOPE_SHOP, null));
        assertThat(noShop.getErrorCode()).isEqualTo(ErrorCode.INVALID_PARAM);

        BizException notMember = assertThrows(BizException.class,
                () -> service.upload(file("a.jpg", JPEG), MediaService.SCOPE_SHOP, 999L));
        assertThat(notMember.getErrorCode()).isEqualTo(ErrorCode.NOT_FOUND);
    }

    @Test
    @DisplayName("⑥ 删除：仅上传者本人；他人删除返回 404 且文件保留")
    void deleteOnlyByOwner() {
        MediaVO vo = service.upload(file("a.jpg", JPEG), MediaService.SCOPE_SHOP, SHOP);

        identity.userId = 999L;
        BizException denied = assertThrows(BizException.class, () -> service.delete(vo.getObjectKey()));
        assertThat(denied.getErrorCode()).isEqualTo(ErrorCode.NOT_FOUND);
        assertThat(storage.files).containsKey(vo.getObjectKey());

        identity.userId = ME;
        service.delete(vo.getObjectKey());
        assertThat(storage.files).doesNotContainKey(vo.getObjectKey());
        assertThat(mapper.rows.get(vo.getObjectKey()).getDeletedAt()).isNotNull();
    }

    @Test
    @DisplayName("⑦ 读取：不存在 / 已删除 / 非法 key 一律 404")
    void readMissingOrIllegal() {
        assertThat(assertThrows(BizException.class, () -> service.read("shops/1/202611/none.jpg")).getErrorCode())
                .isEqualTo(ErrorCode.NOT_FOUND);
        assertThat(assertThrows(BizException.class, () -> service.read("../etc/passwd")).getErrorCode())
                .isEqualTo(ErrorCode.NOT_FOUND);

        MediaVO vo = service.upload(file("a.jpg", JPEG), MediaService.SCOPE_SHOP, SHOP);
        service.read(vo.getObjectKey());           // 未删除时正常
        service.delete(vo.getObjectKey());
        assertThat(assertThrows(BizException.class, () -> service.read(vo.getObjectKey())).getErrorCode())
                .isEqualTo(ErrorCode.NOT_FOUND);
    }

    @Test
    @DisplayName("⑧ 绑定校验：外链/他人店铺素材/未登记 key 都不能绑定到本店")
    void bindingRules() {
        MediaVO mine = service.upload(file("a.jpg", JPEG), MediaService.SCOPE_SHOP, SHOP);
        assertThat(service.requireBindable(List.of(mine.getObjectKey()), SHOP)).hasSize(1);

        // 外链不是本地 key
        assertThat(assertThrows(BizException.class,
                () -> service.requireBindable(List.of("https://images.unsplash.com/a.jpg"), SHOP))
                .getErrorCode()).isEqualTo(ErrorCode.INVALID_PARAM);

        // 未登记
        assertThat(assertThrows(BizException.class,
                () -> service.requireBindable(List.of("shops/1/202611/ghost.jpg"), SHOP))
                .getErrorCode()).isEqualTo(ErrorCode.INVALID_PARAM);

        // 属于别的店
        memberMapper.membership(20L, "owner");
        MediaVO other = service.upload(file("b.jpg", JPEG), MediaService.SCOPE_SHOP, 20L);
        assertThat(assertThrows(BizException.class,
                () -> service.requireBindable(List.of(other.getObjectKey()), SHOP))
                .getErrorCode()).isEqualTo(ErrorCode.INVALID_PARAM);
    }

    /* ---------------- 工具 ---------------- */

    private static MockMultipartFile file(String name, byte[] content) {
        return new MockMultipartFile("file", name, "application/octet-stream", content);
    }

    private static byte[] bytes(int... values) {
        byte[] out = new byte[values.length];
        for (int i = 0; i < values.length; i++) {
            out[i] = (byte) values[i];
        }
        return out;
    }

    /* ---------------- 桩 ---------------- */

    private static class StubIdentity implements Identity {
        long userId = ME;

        @Override public long id() { return userId; }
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
            row.setShopDeletedAt(null);
            memberships.put(shopId, row);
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
        boolean available = true;

        @Override public String storageType() { return "local"; }

        @Override public void store(String objectKey, InputStream in, long sizeBytes) throws IOException {
            files.put(objectKey, in.readAllBytes());
        }

        @Override public StoredFile load(String objectKey) {
            byte[] content = files.get(objectKey);
            return content == null ? null : new StoredFile(new ByteArrayInputStream(content), content.length);
        }

        @Override public boolean delete(String objectKey) {
            return files.remove(objectKey) != null;
        }

        @Override public boolean available() { return available; }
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
}
