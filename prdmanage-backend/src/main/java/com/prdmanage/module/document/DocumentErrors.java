package com.prdmanage.module.document;

import com.prdmanage.common.ApiException;
import java.util.Map;
import org.springframework.http.HttpStatus;

final class DocumentErrors {

    static ApiException missing() {
        return new ApiException(HttpStatus.NOT_FOUND, "RESOURCE_NOT_FOUND", "文档或版本不可访问");
    }

    static ApiException invalid(String field, String message) {
        return new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "VALIDATION_FAILED",
                message, Map.of("fieldErrors", Map.of(field, message)), null);
    }

    static ApiException conflict() {
        return new ApiException(HttpStatus.CONFLICT, "REQUEST_ID_CONFLICT", "同一请求编号已用于其它内容");
    }

    static ApiException versionConflict() {
        return new ApiException(HttpStatus.CONFLICT, "VERSION_CONFLICT", "文档已更新，请刷新后重试");
    }

    static ApiException duplicateVersion() {
        return new ApiException(HttpStatus.CONFLICT, "DUPLICATE_RECORD", "文档已有此版本号");
    }

    static ApiException invalidBatch() {
        return new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "VALIDATION_FAILED", "请提交 1 至 50 条格式有效的文档");
    }

    static ApiException batchTooLarge() {
        return new ApiException(HttpStatus.PAYLOAD_TOO_LARGE, "PAYLOAD_TOO_LARGE", "批量文档请求超过大小限制");
    }
}
