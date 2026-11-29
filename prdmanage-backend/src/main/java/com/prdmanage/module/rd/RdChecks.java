package com.prdmanage.module.rd;

import com.fasterxml.jackson.databind.JsonNode;
import com.prdmanage.common.ApiException;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;

final class RdChecks {
    private RdChecks() {
    }

    static ApiException notFound() {
        return new ApiException(HttpStatus.NOT_FOUND, "RESOURCE_NOT_FOUND", "资源不存在");
    }

    static ApiException field(String field, String message) {
        return new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "VALIDATION_FAILED", message,
                Map.of("fieldErrors", Map.of(field, message)), null);
    }

    static ApiException conflict(String message) {
        return new ApiException(HttpStatus.CONFLICT, "INVALID_TRANSITION", message);
    }

    static ApiException versionConflict() {
        return new ApiException(HttpStatus.CONFLICT, "VERSION_CONFLICT", "记录已更新，请重新读取");
    }

    static ApiException dependency(String message) {
        return new ApiException(HttpStatus.CONFLICT, "DEPENDENCY_EXISTS", message);
    }

    static ApiException deadline(List<String> taskNumbers) {
        return new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "PACKAGE_DEADLINE_EXCEEDED",
                "任务计划完成日必须填写且不能晚于任务包截止日", Map.of("conflicts", taskNumbers), null);
    }

    static void version(Long supplied, long current) {
        if (supplied == null) {
            throw field("version", "请提供当前版本");
        }
        if (supplied != current) {
            throw versionConflict();
        }
    }

    static void updated(int count) {
        if (count != 1) {
            throw versionConflict();
        }
    }

    static Long optionalId(JsonNode node, Long stored, String field) {
        if (node == null || node.isMissingNode()) {
            return stored;
        }
        if (node.isNull()) {
            return null;
        }
        if (node.isTextual() && node.textValue().matches("[1-9][0-9]{0,18}")) {
            try {
                return Long.parseLong(node.textValue());
            } catch (NumberFormatException ignored) {
                throw field(field, "标识超出有效范围");
            }
        }
        throw field(field, "请提供十进制字符串标识");
    }

    static String text(String value, String field) {
        if (value != null && value.getBytes(StandardCharsets.UTF_8).length > 65_535) {
            throw field(field, "文本内容超过 65,535 字节");
        }
        return value;
    }

    static boolean after(LocalDate candidate, LocalDate deadline) {
        return candidate != null && deadline != null && candidate.isAfter(deadline);
    }

    static void plannedDates(LocalDate start, LocalDate end) {
        if (after(start, end)) {
            throw field("plannedEndDate", "计划完成日不能早于计划开始日");
        }
    }
}
