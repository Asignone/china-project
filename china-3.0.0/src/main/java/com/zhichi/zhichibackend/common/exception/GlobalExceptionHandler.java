package com.zhichi.zhichibackend.common.exception;

import com.zhichi.zhichibackend.common.api.ApiResponse;
import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.MultipartException;
import org.springframework.web.servlet.NoHandlerFoundException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

/**
 * 全局异常处理：所有异常都收敛成 { code, message, data } 结构，
 * HTTP 状态码与业务码同时给出，前端既能按状态码也能按 code 判断。
 */
@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    @ExceptionHandler(BizException.class)
    public ResponseEntity<ApiResponse<?>> handleBiz(BizException e, HttpServletRequest req) {
        ErrorCode ec = e.getErrorCode();
        log.info("业务异常 {} {} -> {}", req.getMethod(), req.getRequestURI(), e.getMessage());
        Object data = e.getData();
        ApiResponse<?> body = data == null
                ? ApiResponse.fail(ec.code(), e.getMessage())
                : new ApiResponse<>(ec.code(), e.getMessage(), data);
        return ResponseEntity.status(ec.httpStatus()).body(body);
    }

    @ExceptionHandler({MissingServletRequestParameterException.class,
            MethodArgumentTypeMismatchException.class,
            HttpMessageNotReadableException.class})
    public ResponseEntity<ApiResponse<Void>> handleBadRequest(Exception e, HttpServletRequest req) {
        log.info("参数异常 {} {} -> {}", req.getMethod(), req.getRequestURI(), e.getMessage());
        return ResponseEntity.status(ErrorCode.INVALID_PARAM.httpStatus())
                .body(ApiResponse.fail(ErrorCode.INVALID_PARAM.code(), "请求参数不合法"));
    }

    /**
     * 上传超限（P1）。
     *
     * <p>Spring 在进入 Controller 前就会拒绝超过 {@code spring.servlet.multipart.max-file-size}
     * 的请求，若不单独处理，会被下面的兜底 {@code Exception} 变成 500——前端只能看到"服务暂时不可用"，
     * 用户也不知道是文件太大。这里显式转成 400/40001，并给出可执行提示。
     */
    @ExceptionHandler({MaxUploadSizeExceededException.class, MultipartException.class})
    public ResponseEntity<ApiResponse<Void>> handleUploadTooLarge(Exception e, HttpServletRequest req) {
        log.info("上传被拒 {} {} -> {}", req.getMethod(), req.getRequestURI(), e.getMessage());
        return ResponseEntity.status(ErrorCode.INVALID_PARAM.httpStatus())
                .body(ApiResponse.fail(ErrorCode.INVALID_PARAM.code(), "文件过大或上传格式不正确"));
    }

    /**
     * 路由不存在（W6-4）：未注册的路径必须返回 <b>404/40401</b>，不能被兜底成 500。
     *
     * <p>触发场景：契约冻结 F-04 移除 {@code POST /coupons/mine/{id}/consume} 后，
     * 旧调用方仍会打这个路径；若返回 500，前端会提示"服务不可用"并触发重试，
     * 而正确语义是"该接口不存在"。Spring 6.1+/Boot 4 对未命中路由抛
     * {@link NoResourceFoundException}（静态资源语义），这里显式转成 404。
     */
    @ExceptionHandler({NoHandlerFoundException.class, NoResourceFoundException.class})
    public ResponseEntity<ApiResponse<Void>> handleNoHandler(Exception e, HttpServletRequest req) {
        log.info("路由不存在 {} {}", req.getMethod(), req.getRequestURI());
        return ResponseEntity.status(ErrorCode.NOT_FOUND.httpStatus())
                .body(ApiResponse.fail(ErrorCode.NOT_FOUND.code(), "接口不存在"));
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ApiResponse<Void>> handleOther(Exception e, HttpServletRequest req) {
        log.error("未处理异常 {} {}", req.getMethod(), req.getRequestURI(), e);
        return ResponseEntity.status(ErrorCode.INTERNAL_ERROR.httpStatus())
                .body(ApiResponse.fail(ErrorCode.INTERNAL_ERROR.code(), ErrorCode.INTERNAL_ERROR.message()));
    }
}
