package com.zhichi.zhichibackend.module.media.service;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 媒体 key 规则单测（P1 / L2）。
 *
 * <p>为什么单独测纯函数：读接口的 key 来自 URL，写接口的 key 来自请求体，
 * 两处都靠这套规则挡住目录穿越与任意 URL 注入。规则一旦放宽，接口层的归属校验也救不回来。
 */
class MediaKeyRulesTest {

    @Test
    @DisplayName("① 历史外链识别：http/https 原样兼容，其它不算")
    void externalUrl() {
        assertThat(MediaKeyRules.isExternalUrl("https://images.unsplash.com/photo-1?w=800")).isTrue();
        assertThat(MediaKeyRules.isExternalUrl("HTTP://cdn.example.com/a.jpg")).isTrue();
        assertThat(MediaKeyRules.isExternalUrl("shops/1/202611/a.jpg")).isFalse();
        assertThat(MediaKeyRules.isExternalUrl("//cdn.example.com/a.jpg")).isFalse();
        assertThat(MediaKeyRules.isExternalUrl(null)).isFalse();
    }

    @Test
    @DisplayName("② 合法相对 key：多级目录 / 扩展名 / 数字与短横线")
    void safeRelativeKey() {
        assertThat(MediaKeyRules.isSafeRelativeKey("shops/1/202611/abc123.jpg")).isTrue();
        assertThat(MediaKeyRules.isSafeRelativeKey("users/118/202611/b-2_x.webp")).isTrue();
        assertThat(MediaKeyRules.isSafeRelativeKey("shops/1/products/202611/a.mp4")).isTrue();
    }

    @Test
    @DisplayName("③ 目录穿越与绝对路径：全部拒绝")
    void rejectsTraversalAndAbsolute() {
        assertThat(MediaKeyRules.isSafeRelativeKey("../etc/passwd")).isFalse();
        assertThat(MediaKeyRules.isSafeRelativeKey("shops/../../etc/passwd")).isFalse();
        assertThat(MediaKeyRules.isSafeRelativeKey("/etc/passwd")).isFalse();
        assertThat(MediaKeyRules.isSafeRelativeKey("C:/windows/win.ini")).isFalse();
        assertThat(MediaKeyRules.isSafeRelativeKey("shops\\1\\a.jpg")).isFalse();
        assertThat(MediaKeyRules.isSafeRelativeKey("shops//1/a.jpg")).isFalse();
        assertThat(MediaKeyRules.isSafeRelativeKey("shops/1/")).isFalse();
        assertThat(MediaKeyRules.isSafeRelativeKey("shops/1/a.jpg?x=1")).isFalse();
        assertThat(MediaKeyRules.isSafeRelativeKey("shops/1/中文.jpg")).isFalse();
        assertThat(MediaKeyRules.isSafeRelativeKey("")).isFalse();
        assertThat(MediaKeyRules.isSafeRelativeKey(null)).isFalse();
    }

    @Test
    @DisplayName("④ 超长 key 拒绝（与 media_object.object_key 列宽一致）")
    void rejectsTooLong() {
        String longKey = "shops/1/202611/" + "a".repeat(MediaKeyRules.MAX_KEY_LENGTH) + ".jpg";
        assertThat(MediaKeyRules.isSafeRelativeKey(longKey)).isFalse();
    }

    @Test
    @DisplayName("⑤ 站内绝对路径与文件名提取")
    void rootRelativeAndFileName() {
        assertThat(MediaKeyRules.isRootRelative("/api/v1/media/a.jpg")).isTrue();
        assertThat(MediaKeyRules.isRootRelative("//evil.com/a.jpg")).isFalse();
        assertThat(MediaKeyRules.fileName("shops/1/202611/a.jpg")).isEqualTo("a.jpg");
        assertThat(MediaKeyRules.fileName("")).isEmpty();
    }
}
