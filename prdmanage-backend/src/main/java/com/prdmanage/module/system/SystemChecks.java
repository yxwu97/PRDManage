package com.prdmanage.module.system;

import com.prdmanage.common.ApiException;
import java.util.Locale;
import java.util.Map;
import org.springframework.http.HttpStatus;

public final class SystemChecks {

    private SystemChecks() {
    }

    public static String code(String value, String field) {
        String normalized = value.strip().toUpperCase(Locale.ROOT);
        if (normalized.isEmpty() || normalized.length() > 64) {
            throw field(field, "编号长度需在 1 到 64 字符之间");
        }
        return normalized;
    }

    public static String text(String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }

    public static String status(String status) {
        if (!"ACTIVE".equals(status) && !"DISABLED".equals(status)) {
            throw field("status", "状态应为启用或停用");
        }
        return status;
    }

    public static void version(long current, Long requested) {
        if (requested == null) {
            throw field("version", "缺少当前版本");
        }
        if (current != requested) {
            throw new ApiException(HttpStatus.CONFLICT, "VERSION_CONFLICT", "记录已更新，请重新读取");
        }
    }

    public static ApiException field(String field, String message) {
        return new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "VALIDATION_FAILED",
                message, Map.of("fieldErrors", Map.of(field, message)), null);
    }

    public static ApiException notFound() {
        return new ApiException(HttpStatus.NOT_FOUND, "RESOURCE_NOT_FOUND", "资源不存在");
    }

    public static ApiException invalidTransition() {
        return new ApiException(HttpStatus.CONFLICT, "INVALID_TRANSITION", "当前状态不支持此操作");
    }

    public static String pattern(String value) {
        if (value == null || value.isBlank()) {
            return "%";
        }
        return "%" + value.strip().replace("!", "!!").replace("%", "!%").replace("_", "!_") + "%";
    }

    public static Page page(int number, int size) {
        if (number < 1) {
            throw field("pageNum", "页码应大于零");
        }
        if (size != 10 && size != 20 && size != 50 && size != 100) {
            throw field("pageSize", "每页数量仅支持 10、20、50 或 100");
        }
        return new Page(number, size, ((long) number - 1) * size);
    }

    public record Page(int number, int size, long offset) {
    }
}
