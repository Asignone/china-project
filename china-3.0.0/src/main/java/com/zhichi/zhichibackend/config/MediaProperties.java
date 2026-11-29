package com.zhichi.zhichibackend.config;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * 媒体配置（{@code zhichi.media.*}）—— 本地文件存储优先方案的唯一开关点。
 *
 * <p>方案依据：《执瓷小程序剩余端完善实施计划-V2》§10.2 与 P1 授权书"媒体存储"一节：
 * <ul>
 *   <li>Spring Boot 接收 multipart，后端统一做类型/大小/归属/权限校验；</li>
 *   <li>文件保存到<b>配置指定</b>的独立目录（本类 {@code local.base-dir}），不写死任何路径；</li>
 *   <li>MySQL 只存相对 {@code objectKey}，不存绝对路径与域名；</li>
 *   <li>只实现 {@code LocalFileStorageService}，接口预留 OSS 替换能力；</li>
 *   <li>不接入 OSS SDK / Bucket / 直传签名 / CDN。</li>
 * </ul>
 *
 * <p><b>不硬编码服务器 IP 与域名</b>：对外访问地址由 {@code local.public-base} 显式配置；
 * 留空时按当前请求的 scheme/host/port 推导（开发环境便捷，生产建议配置 CDN 域名）。
 */
@Getter
@Setter
@Component
@ConfigurationProperties(prefix = "zhichi.media")
public class MediaProperties {

    private final Local local = new Local();
    private final Image image = new Image();
    private final Video video = new Video();

    @Getter
    @Setter
    public static class Local {
        /**
         * 本地存储根目录（相对工程根目录或绝对路径）。默认 {@code ./var/uploads}，
         * 位于运行目录之外的建议做法见 deploy 说明：Docker 必须挂持久化卷。
         */
        private String baseDir = "./var/uploads";

        /** 对外访问前缀（如 {@code https://cdn.example.com}）。留空则按请求推导。 */
        private String publicBase = "";
    }

    @Getter
    @Setter
    public static class Image {
        /** 单张图片上限（字节），默认 5MB。 */
        private long maxBytes = 5L * 1024 * 1024;

        /** 允许的图片 MIME（服务端按文件头判定后比对）。 */
        private List<String> contentTypes = new ArrayList<>(List.of("image/jpeg", "image/png", "image/webp"));
    }

    @Getter
    @Setter
    public static class Video {
        /** 单个视频上限（字节），默认 30MB。 */
        private long maxBytes = 30L * 1024 * 1024;

        /** 允许的视频 MIME。 */
        private List<String> contentTypes = new ArrayList<>(List.of("video/mp4", "video/quicktime"));
    }

    /** 图片 MIME 精确匹配（大小写不敏感）。 */
    public boolean acceptsImage(String contentType) {
        return contains(image.getContentTypes(), contentType);
    }

    /** 视频 MIME 精确匹配。 */
    public boolean acceptsVideo(String contentType) {
        return contains(video.getContentTypes(), contentType);
    }

    public List<String> imageContentTypes() {
        return image.getContentTypes().stream().map(s -> s.toLowerCase(Locale.ROOT)).toList();
    }

    public List<String> videoContentTypes() {
        return video.getContentTypes().stream().map(s -> s.toLowerCase(Locale.ROOT)).toList();
    }

    private static boolean contains(List<String> allowed, String value) {
        if (allowed == null || value == null) {
            return false;
        }
        for (String a : allowed) {
            if (a != null && a.equalsIgnoreCase(value.trim())) {
                return true;
            }
        }
        return false;
    }
}
