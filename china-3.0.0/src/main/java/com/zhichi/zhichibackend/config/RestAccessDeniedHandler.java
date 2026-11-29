package com.zhichi.zhichibackend.config;

import com.zhichi.zhichibackend.common.api.ApiResponse;
import com.zhichi.zhichibackend.common.exception.ErrorCode;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

/**
 * 授权失败出口（403）。
 *
 * <p>仅处理"已认证但角色/权限不足"。未认证的请求走
 * {@link RestAuthenticationEntryPoint}（401），两者不可混用：
 * 认证失败用 401，权限不足用 403，越权访问他人资源用 404（方案 §10）。
 */
@Component
public class RestAccessDeniedHandler implements AccessDeniedHandler {

    private static final Logger log = LoggerFactory.getLogger(RestAccessDeniedHandler.class);

    private final ObjectMapper objectMapper;

    public RestAccessDeniedHandler(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    @Override
    public void handle(HttpServletRequest request, HttpServletResponse response,
                       AccessDeniedException accessDeniedException) throws IOException {
        log.info("权限不足 {} {} -> {}/{}", request.getMethod(), request.getRequestURI(),
                ErrorCode.FORBIDDEN.httpStatus(), ErrorCode.FORBIDDEN.code());

        response.resetBuffer();
        response.setStatus(ErrorCode.FORBIDDEN.httpStatus());
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.getWriter().write(objectMapper.writeValueAsString(
                ApiResponse.fail(ErrorCode.FORBIDDEN.code(), ErrorCode.FORBIDDEN.message())));
        response.flushBuffer();
    }
}
