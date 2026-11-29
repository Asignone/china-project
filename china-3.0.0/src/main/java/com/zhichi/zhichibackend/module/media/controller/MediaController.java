package com.zhichi.zhichibackend.module.media.controller;

import com.zhichi.zhichibackend.common.api.ApiResponse;
import com.zhichi.zhichibackend.module.media.dto.MediaVO;
import com.zhichi.zhichibackend.module.media.service.MediaService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.core.io.InputStreamResource;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.time.Duration;
import java.util.Map;

/**
 * 媒体接口（P1）。
 *
 * <pre>
 * POST   /api/v1/media/upload      登录即可（顾客头像 / 评价图 / 匠人店铺素材）
 * GET    /api/v1/media/{objectKey} 公开读取（店铺形象、头像需要未登录可见）
 * DELETE /api/v1/media/{objectKey} 仅上传者本人或管理员；他人资源 404
 * </pre>
 *
 * <p><b>为什么 key 从 URI 里取而不是 {@code @PathVariable}</b>：objectKey 含多级目录
 * （{@code shops/1/202611/xxx.jpg}），单段 {@code {key}} 不跨 {@code /}，用 {@code /**} 才能匹配。
 * 取到的字符串仍要过 {@code MediaKeyRules} 与存储层的目录越界断言。
 *
 * <p><b>公开读取的安全边界</b>：只能读到 {@code media_object} 有登记且未删除的 key，
 * 不能借 {@code ../} 读到存储根目录之外的任何文件（两道校验：key 规则 + {@code normalize().startsWith(root)}）。
 */
@RestController
@RequestMapping("/api/v1/media")
public class MediaController {

    private static final String MEDIA_PREFIX = "/api/v1/media/";

    private final MediaService mediaService;

    public MediaController(MediaService mediaService) {
        this.mediaService = mediaService;
    }

    @PostMapping("/upload")
    public ApiResponse<MediaVO> upload(@RequestParam("file") MultipartFile file,
                                       @RequestParam(name = "scope", required = false) String scope,
                                       @RequestParam(name = "shopId", required = false) Long shopId) {
        return ApiResponse.ok(mediaService.upload(file, scope, shopId));
    }

    @GetMapping("/**")
    public ResponseEntity<InputStreamResource> read(HttpServletRequest request) {
        String objectKey = objectKeyOf(request);
        MediaService.MediaFile file = mediaService.read(objectKey);
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(file.contentType()))
                .contentLength(file.sizeBytes())
                // 店铺形象属公开内容，允许短缓存；改名换 key 即自然失效
                .cacheControl(CacheControl.maxAge(Duration.ofDays(1)).cachePublic())
                .header("X-Content-Type-Options", "nosniff")
                .header(HttpHeaders.CONTENT_DISPOSITION, "inline")
                .body(new InputStreamResource(file.stream()));
    }

    @DeleteMapping("/**")
    public ApiResponse<Map<String, Object>> delete(HttpServletRequest request) {
        String objectKey = objectKeyOf(request);
        mediaService.delete(objectKey);
        return ApiResponse.ok(Map.of("objectKey", objectKey, "deleted", true));
    }

    /** {@code /api/v1/media/a/b.jpg} → {@code a/b.jpg}（不做 decode：合法 key 只含 ASCII 安全字符）。 */
    private static String objectKeyOf(HttpServletRequest request) {
        String uri = request.getRequestURI();
        if (uri == null || !uri.startsWith(MEDIA_PREFIX)) {
            return "";
        }
        return uri.substring(MEDIA_PREFIX.length());
    }
}
