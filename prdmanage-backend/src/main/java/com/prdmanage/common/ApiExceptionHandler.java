package com.prdmanage.common;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.ConstraintViolationException;
import java.util.LinkedHashMap;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.ConcurrencyFailureException;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.ErrorResponse;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.MultipartException;

@RestControllerAdvice
public class ApiExceptionHandler {

    private static final Logger LOG = LoggerFactory.getLogger(ApiExceptionHandler.class);
    private final ApiErrors errors;

    public ApiExceptionHandler(ApiErrors errors) {
        this.errors = errors;
    }

    @ExceptionHandler(ApiException.class)
    public ResponseEntity<Result<Map<String, Object>>> handleApi(HttpServletRequest request, ApiException error) {
        return errors.response(request, error);
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<Result<Map<String, Object>>> handleFields(
            HttpServletRequest request, MethodArgumentNotValidException exception) {
        Map<String, String> fields = new LinkedHashMap<>();
        exception.getBindingResult().getFieldErrors()
                .forEach(field -> fields.putIfAbsent(field.getField(), field.getDefaultMessage()));
        return errors.response(request, new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "VALIDATION_FAILED",
                "请检查请求参数", Map.of("fieldErrors", fields), null));
    }

    @ExceptionHandler(MaxUploadSizeExceededException.class)
    public ResponseEntity<Result<Map<String, Object>>> handleUploadLimit(HttpServletRequest request) {
        return errors.response(request, new ApiException(
                HttpStatus.PAYLOAD_TOO_LARGE, "PAYLOAD_TOO_LARGE", "文件或请求体超过大小限制"));
    }

    @ExceptionHandler({HttpMessageNotReadableException.class, ConstraintViolationException.class,
            HandlerMethodValidationException.class, MultipartException.class})
    public ResponseEntity<Result<Map<String, Object>>> handleInvalidRequest(HttpServletRequest request) {
        return errors.response(request, new ApiException(
                HttpStatus.UNPROCESSABLE_ENTITY, "VALIDATION_FAILED", "请检查请求参数"));
    }

    @ExceptionHandler(DuplicateKeyException.class)
    public ResponseEntity<Result<Map<String, Object>>> handleDuplicate(HttpServletRequest request) {
        return errors.response(request, new ApiException(HttpStatus.CONFLICT, "DUPLICATE_RECORD", "重复记录"));
    }

    @ExceptionHandler({ConcurrencyFailureException.class, DataAccessResourceFailureException.class})
    public ResponseEntity<Result<Map<String, Object>>> handleDataAccess(HttpServletRequest request) {
        return errors.response(request, new ApiException(
                HttpStatus.SERVICE_UNAVAILABLE, "RETRYABLE_TRANSACTION_ERROR", "操作暂时无法完成，请稍后重试"));
    }

    @ExceptionHandler(AccessDeniedException.class)
    public ResponseEntity<Result<Map<String, Object>>> handleForbidden(HttpServletRequest request) {
        return errors.response(request, new ApiException(
                HttpStatus.FORBIDDEN, "OPERATION_FORBIDDEN", "无操作权限"));
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<Result<Map<String, Object>>> handleOther(HttpServletRequest request, Exception error) {
        if (error instanceof ErrorResponse mvcError) {
            HttpStatus status = HttpStatus.resolve(mvcError.getStatusCode().value());
            if (status == HttpStatus.NOT_FOUND) {
                return errors.response(request, new ApiException(status, "RESOURCE_NOT_FOUND", "资源不存在"));
            }
            if (status == HttpStatus.BAD_REQUEST) {
                return handleInvalidRequest(request);
            }
            if (status != null && status.is4xxClientError()) {
                return errors.response(request, new ApiException(status, status.name(), "请求无法处理"));
            }
        }
        LOG.error("requestId={} exception={}", RequestIds.get(request), error.getClass().getName());
        return errors.response(request, new ApiException(
                HttpStatus.INTERNAL_SERVER_ERROR, "INTERNAL_ERROR", "服务器处理请求失败"));
    }
}
