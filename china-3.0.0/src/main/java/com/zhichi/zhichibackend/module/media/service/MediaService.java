package com.zhichi.zhichibackend.module.media.service;

import com.zhichi.zhichibackend.common.auth.Identity;
import com.zhichi.zhichibackend.common.auth.ShopGuard;
import com.zhichi.zhichibackend.common.exception.BizException;
import com.zhichi.zhichibackend.common.exception.ErrorCode;
import com.zhichi.zhichibackend.config.MediaProperties;
import com.zhichi.zhichibackend.module.media.dto.MediaVO;
import com.zhichi.zhichibackend.module.media.mapper.MediaObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * 媒体服务（P1）：上传 / 读取 / 删除 / 绑定校验。
 *
 * <p><b>校验顺序（不可调整）</b>：登录态（Security）→ 角色/归属 → 文件类型（文件头）→ 大小 → 落盘 → 登记。
 * 先判归属再读文件内容，避免未授权请求把大文件读进内存。
 *
 * <p><b>类型判定不信客户端</b>：{@code Content-Type} 与扩展名都可伪造，这里按<b>文件头魔数</b>判定
 * （JPEG/PNG/WEBP/MP4/MOV），再与配置白名单比对；判定不出的一律 400。
 *
 * <p><b>归属</b>：
 * <ul>
 *   <li>上传：{@code scope=shop|product} 必须显式带 {@code shopId} 且当前用户是该店有效成员；</li>
 *   <li>删除：仅上传者本人或管理员；他人资源返回 404（不暴露"这个 key 存在"）；</li>
 *   <li>绑定：key 必须已登记、未删除，且属于本店或本人上传。</li>
 * </ul>
 */
@Service
public class MediaService {

    private static final Logger log = LoggerFactory.getLogger(MediaService.class);

    public static final String SCOPE_AVATAR = "avatar";
    public static final String SCOPE_SHOP = "shop";
    public static final String SCOPE_PRODUCT = "product";
    public static final String SCOPE_REVIEW = "review";
    public static final String SCOPE_AFTERSALE = "aftersale";

    private static final Set<String> SCOPES = Set.of(
            SCOPE_AVATAR, SCOPE_SHOP, SCOPE_PRODUCT, SCOPE_REVIEW, SCOPE_AFTERSALE);

    private static final DateTimeFormatter MONTH = DateTimeFormatter.ofPattern("yyyyMM");

    private final MediaProperties properties;
    private final FileStorageService storage;
    private final MediaObjectMapper mapper;
    private final MediaUrlResolver urlResolver;
    private final Identity identity;
    private final ShopGuard shopGuard;

    public MediaService(MediaProperties properties,
                        FileStorageService storage,
                        MediaObjectMapper mapper,
                        MediaUrlResolver urlResolver,
                        Identity identity,
                        ShopGuard shopGuard) {
        this.properties = properties;
        this.storage = storage;
        this.mapper = mapper;
        this.urlResolver = urlResolver;
        this.identity = identity;
        this.shopGuard = shopGuard;
    }

    /* ============================================================
     * 1. 上传
     * ============================================================ */

    public MediaVO upload(MultipartFile file, String scope, Long shopId) {
        if (file == null || file.isEmpty()) {
            throw BizException.invalidParam("请选择要上传的文件");
        }
        String normalizedScope = normalizeScope(scope);
        Long boundShopId = requireShopScope(normalizedScope, shopId);

        if (!storage.available()) {
            // 显式失败：绝不返回一个"看起来成功"的 key
            throw new BizException(ErrorCode.INTERNAL_ERROR, "媒体存储不可用，请联系管理员");
        }

        Detected detected = detect(file);
        enforceLimit(detected.mime(), file.getSize());

        String objectKey = buildKey(normalizedScope, boundShopId, detected.extension());
        try (InputStream in = file.getInputStream()) {
            storage.store(objectKey, in, file.getSize());
        } catch (IOException e) {
            log.error("媒体落盘失败 scope={} shopId={} size={}", normalizedScope, boundShopId, file.getSize(), e);
            throw new BizException(ErrorCode.INTERNAL_ERROR, "文件保存失败，请稍后重试");
        }

        MediaObjectMapper.MediaObjectRow row = new MediaObjectMapper.MediaObjectRow();
        row.setObjectKey(objectKey);
        row.setOwnerUserId(identity.id());
        row.setScope(normalizedScope);
        row.setShopId(boundShopId);
        row.setContentType(detected.mime());
        row.setSizeBytes(file.getSize());
        row.setOriginalName(safeOriginalName(file.getOriginalFilename()));
        row.setStorage(storage.storageType());
        try {
            mapper.insert(row);
        } catch (RuntimeException e) {
            // 登记失败必须把文件删掉，否则留下无主文件（磁盘泄漏且无法被删除接口触达）
            try {
                storage.delete(objectKey);
            } catch (IOException ignored) {
                log.warn("登记失败后清理文件失败 key={}", objectKey);
            }
            throw e;
        }
        log.info("媒体上传成功 userId={} scope={} shopId={} type={} size={}",
                identity.id(), normalizedScope, boundShopId, detected.mime(), file.getSize());
        return MediaVO.from(row, urlResolver.toUrl(objectKey));
    }

    private String normalizeScope(String scope) {
        if (scope == null || scope.isBlank()) {
            return SCOPE_AVATAR;
        }
        String s = scope.trim().toLowerCase(Locale.ROOT);
        if (!SCOPES.contains(s)) {
            throw BizException.invalidParam("不支持的媒体用途：" + scope);
        }
        return s;
    }

    /** 店铺/作品素材必须带 shopId 且当前用户是该店成员；其它用途不允许挂 shopId。 */
    private Long requireShopScope(String scope, Long shopId) {
        boolean shopScoped = SCOPE_SHOP.equals(scope) || SCOPE_PRODUCT.equals(scope);
        if (!shopScoped) {
            if (shopId != null) {
                throw BizException.invalidParam("该用途不需要 shopId");
            }
            return null;
        }
        if (shopId == null) {
            throw BizException.invalidParam("店铺素材必须指定 shopId");
        }
        shopGuard.requireMember(shopId);
        return shopId;
    }

    private void enforceLimit(String mime, long size) {
        if (properties.acceptsImage(mime)) {
            if (size > properties.getImage().getMaxBytes()) {
                throw BizException.invalidParam("图片不能超过 "
                        + toMb(properties.getImage().getMaxBytes()) + "MB");
            }
            return;
        }
        if (properties.acceptsVideo(mime)) {
            if (size > properties.getVideo().getMaxBytes()) {
                throw BizException.invalidParam("视频不能超过 "
                        + toMb(properties.getVideo().getMaxBytes()) + "MB");
            }
            return;
        }
        throw BizException.invalidParam("不支持的文件类型，仅支持图片 "
                + String.join("/", properties.imageContentTypes())
                + " 与视频 " + String.join("/", properties.videoContentTypes()));
    }

    private static String toMb(long bytes) {
        long mb = Math.max(1, bytes / (1024 * 1024));
        return String.valueOf(mb);
    }

    private String buildKey(String scope, Long shopId, String extension) {
        String month = LocalDate.now().format(MONTH);
        String name = UUID.randomUUID().toString().replace("-", "") + "." + extension;
        return switch (scope) {
            case SCOPE_SHOP -> "shops/" + shopId + "/" + month + "/" + name;
            case SCOPE_PRODUCT -> "shops/" + shopId + "/products/" + month + "/" + name;
            default -> "users/" + identity.id() + "/" + month + "/" + name;
        };
    }

    private static String safeOriginalName(String name) {
        if (name == null || name.isBlank()) {
            return "";
        }
        String trimmed = name.trim();
        // 只保留最后一段，去掉任何路径成分与协议头，避免把客户端路径写进库
        int slash = Math.max(trimmed.lastIndexOf('/'), trimmed.lastIndexOf('\\'));
        String base = slash >= 0 ? trimmed.substring(slash + 1) : trimmed;
        return base.length() > 120 ? base.substring(0, 120) : base;
    }

    /* ============================================================
     * 2. 读取
     * ============================================================ */

    public MediaFile read(String objectKey) {
        if (!MediaKeyRules.isSafeRelativeKey(objectKey)) {
            throw BizException.notFound("文件");
        }
        MediaObjectMapper.MediaObjectRow row = mapper.selectByKey(objectKey);
        if (row == null) {
            throw BizException.notFound("文件");
        }
        try {
            FileStorageService.StoredFile stored = storage.load(objectKey);
            if (stored == null) {
                // DB 有登记但磁盘没有：属于数据不一致，对外仍按"不存在"，日志留痕便于排障
                log.warn("媒体登记存在但文件缺失 key={}", objectKey);
                throw BizException.notFound("文件");
            }
            return new MediaFile(stored.stream(), row.getContentType(), stored.sizeBytes());
        } catch (IOException e) {
            log.warn("媒体读取失败 key={}", objectKey, e);
            throw BizException.notFound("文件");
        }
    }

    /* ============================================================
     * 3. 删除
     * ============================================================ */

    public void delete(String objectKey) {
        if (!MediaKeyRules.isSafeRelativeKey(objectKey)) {
            throw BizException.notFound("文件");
        }
        MediaObjectMapper.MediaObjectRow row = mapper.selectByKey(objectKey);
        if (row == null) {
            throw BizException.notFound("文件");
        }
        boolean admin = identity.hasRole("admin");
        if (!admin && !row.getOwnerUserId().equals(identity.id())) {
            // 404 而不是 403：403 等于告诉对方"这个 key 存在但不是你的"
            throw BizException.notFound("文件");
        }
        try {
            storage.delete(objectKey);
        } catch (IOException e) {
            log.warn("删除媒体文件失败 key={}（继续软删元数据）", objectKey, e);
        }
        mapper.softDelete(row.getId(), LocalDateTime.now());
    }

    /* ============================================================
     * 4. 绑定校验（供店铺/作品装修调用）
     * ============================================================ */

    /**
     * 校验一组 key 可以绑定到指定店铺，并返回 key → 元数据。
     *
     * <p>规则：必须是本地上传的相对 key（历史外链由调用方单独兼容）、已登记未删除，
     * 且 {@code media_object.shop_id} 等于目标店铺（或上传者就是当前用户且未挂店铺）。
     * 任一不满足 → 400，明确指出哪个 key 不可用。
     */
    public Map<String, MediaObjectMapper.MediaObjectRow> requireBindable(Collection<String> keys, long shopId) {
        List<String> distinct = keys.stream().filter(k -> k != null && !k.isBlank())
                .map(String::trim).distinct().toList();
        if (distinct.isEmpty()) {
            return Map.of();
        }
        for (String key : distinct) {
            if (!MediaKeyRules.isSafeRelativeKey(key)) {
                throw BizException.invalidParam("装修只接受本地上传的媒体 key：" + MediaKeyRules.fileName(key));
            }
        }
        List<MediaObjectMapper.MediaObjectRow> rows = mapper.selectByKeys(distinct);
        Map<String, MediaObjectMapper.MediaObjectRow> byKey = new HashMap<>();
        for (MediaObjectMapper.MediaObjectRow row : rows) {
            byKey.put(row.getObjectKey(), row);
        }
        long me = identity.id();
        for (String key : distinct) {
            MediaObjectMapper.MediaObjectRow row = byKey.get(key);
            if (row == null) {
                throw BizException.invalidParam("媒体不存在或已删除：" + MediaKeyRules.fileName(key));
            }
            boolean sameShop = row.getShopId() != null && row.getShopId() == shopId;
            boolean ownUnbound = row.getShopId() == null && row.getOwnerUserId().equals(me);
            if (!sameShop && !ownUnbound) {
                // 他人店铺的素材被拿来绑定：按"不可用"处理，不回显对方 shopId
                throw BizException.invalidParam("媒体不属于该店铺：" + MediaKeyRules.fileName(key));
            }
        }
        return byKey;
    }

    /** 读取结果（流由调用方关闭）。 */
    public record MediaFile(InputStream stream, String contentType, long sizeBytes) {
    }

    /* ============================================================
     * 5. 文件头判定
     * ============================================================ */

    private Detected detect(MultipartFile file) {
        byte[] head;
        try (InputStream in = file.getInputStream()) {
            head = in.readNBytes(16);
        } catch (IOException e) {
            throw BizException.invalidParam("文件读取失败");
        }
        Detected detected = sniff(head);
        if (detected == null) {
            throw BizException.invalidParam("无法识别的文件格式（仅支持 JPEG/PNG/WEBP/MP4/MOV）");
        }
        return detected;
    }

    /**
     * 按魔数判定类型。
     *
     * <p>不依赖 {@code Content-Type}、不依赖扩展名——两者都由客户端控制。
     */
    static Detected sniff(byte[] h) {
        if (h == null || h.length < 12) {
            return null;
        }
        if ((h[0] & 0xFF) == 0xFF && (h[1] & 0xFF) == 0xD8 && (h[2] & 0xFF) == 0xFF) {
            return new Detected("image/jpeg", "jpg");
        }
        if ((h[0] & 0xFF) == 0x89 && h[1] == 'P' && h[2] == 'N' && h[3] == 'G'
                && (h[4] & 0xFF) == 0x0D && (h[5] & 0xFF) == 0x0A
                && (h[6] & 0xFF) == 0x1A && (h[7] & 0xFF) == 0x0A) {
            return new Detected("image/png", "png");
        }
        if (h[0] == 'R' && h[1] == 'I' && h[2] == 'F' && h[3] == 'F'
                && h[8] == 'W' && h[9] == 'E' && h[10] == 'B' && h[11] == 'P') {
            return new Detected("image/webp", "webp");
        }
        if (h[4] == 'f' && h[5] == 't' && h[6] == 'y' && h[7] == 'p') {
            // brand: "qt  " → QuickTime(.mov)，其余（isom/mp42/avc1…）按 mp4 处理
            boolean quicktime = h[8] == 'q' && h[9] == 't';
            return quicktime
                    ? new Detected("video/quicktime", "mov")
                    : new Detected("video/mp4", "mp4");
        }
        return null;
    }

    record Detected(String mime, String extension) {
    }
}
