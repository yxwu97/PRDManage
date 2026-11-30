package com.prdmanage.module.issue;

import com.fasterxml.jackson.databind.JsonNode;
import com.prdmanage.common.ApiException;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;

public final class IssueChecks {
    private IssueChecks() {
    }

    public static ApiException field(String field, String message) {
        return new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "VALIDATION_FAILED", message,
                Map.of("fieldErrors", Map.of(field, message)), null);
    }

    static ApiException notFound() {
        return new ApiException(HttpStatus.NOT_FOUND, "RESOURCE_NOT_FOUND", "工单不存在");
    }

    static ApiException invalidTransition(String message) {
        return new ApiException(HttpStatus.CONFLICT, "INVALID_TRANSITION", message);
    }

    static ApiException versionConflict() {
        return new ApiException(HttpStatus.CONFLICT, "VERSION_CONFLICT", "工单已更新，请重新读取");
    }

    static void requireVersion(long supplied, long actual) {
        if (supplied != actual) {
            throw versionConflict();
        }
    }

    static ApiException dependency(List<String> numbers) {
        return new ApiException(HttpStatus.CONFLICT, "DEPENDENCY_EXISTS", "请先处理派生任务的来源关联",
                Map.of("conflicts", numbers), null);
    }

    public static boolean present(JsonNode node) {
        return node != null && !node.isMissingNode();
    }

    public static Long optionalId(JsonNode node, Long prior, String field) {
        if (!present(node)) {
            return prior;
        }
        if (node.isNull()) {
            return null;
        }
        return id(node.isTextual() ? node.textValue() : null, field);
    }

    public static Long nullableLinkId(JsonNode node, Long prior, String field) {
        if (!present(node)) return prior;
        if (node.isNull() || node.isIntegralNumber() && node.asText().equals("0")
                || node.isTextual() && (node.textValue().isBlank() || node.textValue().strip().equals("0"))) {
            return null;
        }
        return optionalId(node, prior, field);
    }

    public static LocalDate businessDate(JsonNode node, LocalDate prior, String field, boolean allowBlank) {
        return IssueRules.businessDate(node, prior, field, allowBlank);
    }

    public static long id(String raw, String field) {
        if (raw != null && raw.matches("[1-9][0-9]{0,18}")) {
            try {
                return Long.parseLong(raw);
            } catch (NumberFormatException ignored) {
                throw field(field, "标识超出有效范围");
            }
        }
        throw field(field, "请提供十进制字符串标识");
    }

    public static String text(JsonNode node, String prior, String field) {
        if (!present(node)) {
            return prior;
        }
        if (node.isNull()) {
            return null;
        }
        if (node.isTextual()) {
            return node.textValue();
        }
        throw field(field, "请提供文本");
    }

    public static String boundedText(String value, String field) {
        if (value != null && value.getBytes(StandardCharsets.UTF_8).length > 65_535) {
            throw field(field, "文本超出长度限制");
        }
        return value;
    }

    public static String title(String value) {
        if (value == null || value.isBlank() || value.length() > 200) {
            throw field("title", "请输入不超过 200 字的标题");
        }
        return value.strip();
    }
}
