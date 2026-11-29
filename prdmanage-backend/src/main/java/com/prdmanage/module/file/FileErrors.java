package com.prdmanage.module.file;

import com.prdmanage.common.ApiException;
import org.springframework.http.HttpStatus;

final class FileErrors {

    private FileErrors() {
    }

    static ApiException notFound() {
        return new ApiException(HttpStatus.NOT_FOUND, "RESOURCE_NOT_FOUND", "文件不可访问");
    }

    static ApiException unavailable() {
        return new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "RETRYABLE_STORAGE_ERROR", "文件暂时不可用，请稍后重试");
    }

    static ApiException invalidBinding() {
        return new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "INVALID_FILE_BINDING", "文件已失效或不能用于此处");
    }

    static ApiException tooLarge() {
        return new ApiException(HttpStatus.PAYLOAD_TOO_LARGE, "PAYLOAD_TOO_LARGE", "单个文件不能超过 50 MiB");
    }

    static ApiException invalidFormat() {
        return new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "UNSUPPORTED_FILE_TYPE", "此用途不支持该文件格式");
    }

    static ApiException unsupportedPreview() {
        return new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "PREVIEW_UNSUPPORTED", "文件无法预览，请下载查看");
    }
}
