package com.zhichi.zhichibackend.module.media.service;

import com.zhichi.zhichibackend.config.MediaProperties;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

/**
 * 媒体 URL 解析（P1）—— 一处决定"库里存的值怎么变成前端能用的地址"。
 *
 * <p>三条规则（与 P1 授权"历史图片 URL 兼容"一致）：
 * <ol>
 *   <li>完整 {@code http(s)://} 外链：<b>原样返回</b>，不批量改写历史数据（unsplash 等继续可用）；</li>
 *   <li>站内绝对路径（以 {@code /} 开头）：原样返回；</li>
 *   <li>相对 objectKey：拼成 {@code <publicBase>/api/v1/media/<key>}。</li>
 * </ol>
 *
 * <p>{@code publicBase} 优先取 {@code zhichi.media.local.public-base}（生产应配 CDN/网关域名）；
 * 留空时按<b>当前请求</b>的 scheme/host/port 推导——这样不写死 IP 或域名，开发机换网段也不用改代码。
 */
@Component
public class MediaUrlResolver {

    private final MediaProperties properties;

    public MediaUrlResolver(MediaProperties properties) {
        this.properties = properties;
    }

    /** 库值（object_key 或历史外链）→ 前端可直接使用的地址。空值返回空串，不返回 null。 */
    public String toUrl(String stored) {
        if (stored == null || stored.isBlank()) {
            return "";
        }
        String value = stored.trim();
        if (MediaKeyRules.isExternalUrl(value) || MediaKeyRules.isRootRelative(value)) {
            return value;
        }
        if (!MediaKeyRules.isSafeRelativeKey(value)) {
            // 脏数据（绝对路径 / 反斜杠 / ..）：不回显成可点地址，避免把内部路径泄露给前端
            return "";
        }
        return base() + "/api/v1/media/" + value;
    }

    /** 媒体访问前缀（不含末尾斜杠）。 */
    private String base() {
        String configured = properties.getLocal().getPublicBase();
        if (configured != null && !configured.isBlank()) {
            return trimTrailingSlash(configured.trim());
        }
        HttpServletRequest request = currentRequest();
        if (request == null) {
            // 无请求上下文（单测/后台任务）：返回站内相对前缀，调用方不应据此渲染
            return "";
        }
        String scheme = request.getScheme();
        int port = request.getServerPort();
        String host = request.getServerName();
        boolean defaultPort = ("http".equals(scheme) && port == 80) || ("https".equals(scheme) && port == 443);
        return scheme + "://" + host + (defaultPort ? "" : ":" + port);
    }

    private static String trimTrailingSlash(String value) {
        String v = value;
        while (v.endsWith("/")) {
            v = v.substring(0, v.length() - 1);
        }
        return v;
    }

    private static HttpServletRequest currentRequest() {
        RequestAttributes attributes = RequestContextHolder.getRequestAttributes();
        if (attributes instanceof ServletRequestAttributes servletAttributes) {
            return servletAttributes.getRequest();
        }
        return null;
    }
}
