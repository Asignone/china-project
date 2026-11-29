package com.zhichi.zhichibackend.support;

import com.zhichi.zhichibackend.config.MediaProperties;
import com.zhichi.zhichibackend.module.media.service.MediaUrlResolver;

/**
 * 测试用 {@link MediaUrlResolver}：固定 {@code public-base}，不依赖请求上下文。
 *
 * <p>为什么需要它：媒体 URL 解析在生产环境按"当前请求的 host"推导（不写死 IP），
 * 但在单测里没有 HttpServletRequest，`base()` 会返回空串，断言就变成
 * {@code /api/v1/media/...} 这种与真实运行不一致的形态。
 * 这里显式给一个固定基址，让断言与线上形态一致，同时不引入任何 IP 常量到生产代码。
 */
public final class TestMediaResolver {

    /** 测试基址：不是真实地址，只用于拼出稳定的期望值。 */
    public static final String BASE = "http://media.test";

    private TestMediaResolver() {
    }

    public static MediaUrlResolver create() {
        MediaProperties properties = new MediaProperties();
        properties.getLocal().setPublicBase(BASE);
        return new MediaUrlResolver(properties);
    }
}
