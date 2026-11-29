package com.zhichi.zhichibackend.config;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.util.Arrays;
import java.util.List;

/**
 * 跨域来源白名单（W5 Stage 0，{@code zhichi.cors.*}）。
 *
 * <p><b>为什么不再用 {@code allowedOriginPatterns("*")}</b>：通配符意味着任意站点都能
 * 在浏览器里带着用户身份调用本 API。虽然我们用的是 Bearer token（没有 Cookie），
 * 风险低于凭据型跨域，但"生产全放开"仍然是不可接受的默认值——一旦后续引入 Cookie
 * 或浏览器端存储，通配符会立刻变成真实漏洞。生产必须是显式清单。
 *
 * <p>开发默认值只放 Vite 开发服务器（{@code 5173}）与本地回环，
 * 覆盖本仓库 {@code admin-web} 的实际用法；其它来源请显式追加，不要图省事改成 {@code *}。
 */
@Getter
@Setter
@Component
@ConfigurationProperties(prefix = "zhichi.cors")
public class CorsProperties {

    /** 逗号分隔的来源清单，必须带协议与端口（如 {@code https://admin.example.com}）。 */
    private String allowedOrigins = "http://localhost:5173,http://127.0.0.1:5173";

    /** 切分、去空白后的清单。 */
    public List<String> origins() {
        if (allowedOrigins == null || allowedOrigins.isBlank()) {
            return List.of();
        }
        return Arrays.stream(allowedOrigins.split(","))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .toList();
    }

    /** 是否含通配符（生产禁止）。 */
    public boolean hasWildcard() {
        return origins().stream().anyMatch(o -> o.contains("*"));
    }
}
