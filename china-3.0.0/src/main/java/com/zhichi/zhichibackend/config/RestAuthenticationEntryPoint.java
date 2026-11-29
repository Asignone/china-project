package com.zhichi.zhichibackend.config;

import com.zhichi.zhichibackend.common.api.ApiResponse;
import com.zhichi.zhichibackend.common.exception.ErrorCode;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

/**
 * 认证失败出口（401）。
 *
 * <p>过滤器阶段发生的失败尚未进入 DispatcherServlet，{@code @RestControllerAdvice} 不会被调用，
 * 因此必须在这里直接写响应体，且结构与 {@link ApiResponse} 完全一致：
 * {@code {code,message,data:null,timestamp}}。
 *
 * <p>默认输出 40101（未认证）。后续 JwtAuthenticationFilter（T10）判定出
 * "签名无效 / 已过期 / 账号禁用" 时，调用 {@link #write} 传对应 ErrorCode，
 * 以区分 40102 / 40103 / 40105。
 *
 * <p>注意：必须使用 Jackson 3 的 {@code tools.jackson.databind.ObjectMapper}，
 * 不能用 Jackson 2 的 {@code com.fasterxml.jackson.databind.ObjectMapper}。
 */
@Component
public class RestAuthenticationEntryPoint implements AuthenticationEntryPoint {

    private static final Logger log = LoggerFactory.getLogger(RestAuthenticationEntryPoint.class);

    private final ObjectMapper objectMapper;

    public RestAuthenticationEntryPoint(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    @Override
    public void commence(HttpServletRequest request, HttpServletResponse response,
                         AuthenticationException authException) throws IOException {
        write(request, response, ErrorCode.UNAUTHORIZED);
    }

    /** 供过滤器按失败原因输出 40101 / 40102 / 40103 / 40105。 */
    public void write(HttpServletRequest request, HttpServletResponse response, ErrorCode errorCode)
            throws IOException {
        log.info("认证失败 {} {} -> {}/{}", request.getMethod(), request.getRequestURI(),
                errorCode.httpStatus(), errorCode.code());
        // 只记录状态与原因，绝不打印 token 内容
        response.resetBuffer();
        response.setStatus(errorCode.httpStatus());
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.getWriter().write(toJson(errorCode));
        response.flushBuffer();
    }

    private String toJson(ErrorCode errorCode) {
        return objectMapper.writeValueAsString(ApiResponse.fail(errorCode.code(), errorCode.message()));
    }
}
