package com.prdmanage.module.integration;

import com.prdmanage.common.ApiException;
import java.time.LocalDate;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.springframework.http.HttpStatus;

final class IntegrationChecks {
    private IntegrationChecks() {}

    static String optional(String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }

    static String number(String value, String field) {
        String normalized = value.strip().toUpperCase(Locale.ROOT);
        if (normalized.length() > 64) throw field(field, "编号不能超过 64 个字符");
        return normalized;
    }

    static long offset(int num, int size) {
        if (num <= 0 || !List.of(10, 20, 50, 100).contains(size)) {
            throw field("pageSize", "无效分页参数，页大小须为 10、20、50 或 100");
        }
        return (num - 1L) * size;
    }

    static void dates(LocalDate start, LocalDate end) {
        if (start != null && end != null && start.isAfter(end)) {
            throw field("plannedEndDate", "计划完成日期不能早于开始日期");
        }
    }

    static void version(long current, Long requested) {
        if (requested == null) throw field("version", "请填写记录版本");
        if (current != requested) throw new ApiException(HttpStatus.CONFLICT, "VERSION_CONFLICT", "记录已更新，请重新读取");
    }

    static void updated(int rows) {
        if (rows != 1) throw new ApiException(HttpStatus.CONFLICT, "VERSION_CONFLICT", "记录已更新，请重新读取");
    }

    static ApiException missing() {
        return new ApiException(HttpStatus.NOT_FOUND, "RESOURCE_NOT_FOUND", "记录不存在或不可访问");
    }

    static ApiException invalidAction() {
        return new ApiException(HttpStatus.CONFLICT, "INVALID_TRANSITION", "当前状态不允许该操作");
    }

    static ApiException dependency() {
        return new ApiException(HttpStatus.CONFLICT, "DEPENDENCY_EXISTS", "仍有依赖记录，无法执行");
    }

    static ApiException archived() {
        return new ApiException(HttpStatus.CONFLICT, "OBJECT_ARCHIVED", "归档项目只读");
    }

    static ApiException field(String field, String message) {
        return new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "VALIDATION_FAILED", message,
                Map.of("fieldErrors", Map.of(field, message)), null);
    }
}
