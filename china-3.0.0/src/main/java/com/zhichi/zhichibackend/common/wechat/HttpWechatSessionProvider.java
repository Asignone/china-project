package com.zhichi.zhichibackend.common.wechat;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import com.zhichi.zhichibackend.common.exception.BizException;
import com.zhichi.zhichibackend.common.exception.ErrorCode;
import com.zhichi.zhichibackend.config.WechatProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Set;

/**
 * 真实微信会话通道（W6-2）：调用 {@code sns/jscode2session}。
 *
 * <p><b>与生产同构</b>：这部分代码没有"测试分支"，配置了 appid/secret 就走它；
 * 未配置时由 {@link com.zhichi.zhichibackend.config.WechatConfig} 装配其它实现，
 * 因此本类不需要任何 if(dev) 判断。
 *
 * <p><b>安全约定</b>：
 * <ul>
 *   <li>secret 拼进 URL 但<b>绝不进日志</b>，异常文案只带 errcode/errmsg；</li>
 *   <li>微信返回 {@code errcode} 非 0 一律失败：{@code 40029/40163}（code 无效/已用）→
 *       {@link ErrorCode#WECHAT_CODE_INVALID}；其它（频率限制、系统繁忙）→
 *       {@link ErrorCode#WECHAT_PROVIDER_UNAVAILABLE}，让前端提示"稍后再试"而不是"重新授权"；</li>
 *   <li>网络失败/超时同样按通道不可用处理，<b>不降级为本地登录</b>。</li>
 * </ul>
 */
public class HttpWechatSessionProvider implements WechatSessionProvider {

    private static final Logger log = LoggerFactory.getLogger(HttpWechatSessionProvider.class);

    private static final String ENDPOINT = "https://api.weixin.qq.com/sns/jscode2session";
    private static final String GRANT_TYPE = "authorization_code";

    /** code 无效 / 已被使用：让用户重新 wx.login，而不是"稍后重试"。 */
    private static final Set<Integer> CODE_INVALID_ERRCODES = Set.of(40029, 40163, 41008);

    private final WechatProperties properties;
    private final ObjectMapper objectMapper;
    private final HttpClient httpClient;

    public HttpWechatSessionProvider(WechatProperties properties, ObjectMapper objectMapper) {
        this.properties = properties;
        this.objectMapper = objectMapper;
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofMillis(properties.getTimeoutMs()))
                .build();
    }

    @Override
    public WechatSession code2Session(String jsCode) {
        if (jsCode == null || jsCode.isBlank()) {
            throw new BizException(ErrorCode.WECHAT_CODE_INVALID);
        }

        String url = ENDPOINT
                + "?appid=" + encode(properties.getAppid())
                + "&secret=" + encode(properties.getSecret())
                + "&js_code=" + encode(jsCode.trim())
                + "&grant_type=" + GRANT_TYPE;

        JsonNode body;
        try {
            HttpRequest request = HttpRequest.newBuilder(URI.create(url))
                    .timeout(Duration.ofMillis(properties.getTimeoutMs()))
                    .GET()
                    .build();
            HttpResponse<String> response = httpClient.send(request,
                    HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (response.statusCode() != 200) {
                log.error("微信 jscode2session 返回非 200：status={}", response.statusCode());
                throw new BizException(ErrorCode.WECHAT_PROVIDER_UNAVAILABLE);
            }
            body = objectMapper.readTree(response.body());
        } catch (BizException e) {
            throw e;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            log.error("微信 jscode2session 被中断");
            throw new BizException(ErrorCode.WECHAT_PROVIDER_UNAVAILABLE);
        } catch (Exception e) {
            // 不打 URL（含 secret），只打异常类型
            log.error("微信 jscode2session 调用失败：{}", e.getClass().getSimpleName());
            throw new BizException(ErrorCode.WECHAT_PROVIDER_UNAVAILABLE);
        }

        int errcode = body.path("errcode").asInt(0);
        if (errcode != 0) {
            String errmsg = body.path("errmsg").asText("");
            log.warn("微信 jscode2session 拒绝：errcode={} errmsg={}", errcode, errmsg);
            if (CODE_INVALID_ERRCODES.contains(errcode)) {
                throw new BizException(ErrorCode.WECHAT_CODE_INVALID);
            }
            throw new BizException(ErrorCode.WECHAT_PROVIDER_UNAVAILABLE);
        }

        String openid = body.path("openid").asText("");
        if (openid.isBlank()) {
            log.error("微信 jscode2session 成功但缺少 openid");
            throw new BizException(ErrorCode.WECHAT_PROVIDER_UNAVAILABLE);
        }
        String unionid = body.path("unionid").asText("");
        return new WechatSession(openid, unionid.isBlank() ? null : unionid, false);
    }

    @Override
    public String providerName() {
        return "wechat-api";
    }

    @Override
    public boolean deliversRealSession() {
        return true;
    }

    private static String encode(String value) {
        return URLEncoder.encode(value == null ? "" : value, StandardCharsets.UTF_8);
    }
}
