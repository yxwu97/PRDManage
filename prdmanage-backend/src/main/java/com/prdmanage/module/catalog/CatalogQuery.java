package com.prdmanage.module.catalog;

import com.fasterxml.jackson.databind.JsonNode;
import com.prdmanage.module.access.ObjectScopePolicy.SqlScope;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import org.springframework.jdbc.core.simple.JdbcClient;

final class CatalogQuery {

    private final Map<String, Object> arguments = new LinkedHashMap<>();

    String scope(SqlScope scope, String prefix) {
        String clause = scope.predicate();
        for (var entry : scope.parameters().entrySet()) {
            String oldKey = entry.getKey();
            String newKey = prefix + oldKey;
            clause = clause.replaceAll(":" + java.util.regex.Pattern.quote(oldKey) + "\\b", ":" + newKey);
            put(newKey, entry.getValue());
        }
        return "(" + clause + ")";
    }

    String bind(String condition, String parameter, Object value) {
        put(parameter, value);
        return " AND " + condition;
    }

    void put(String parameter, Object value) {
        arguments.put(parameter, value);
    }

    JdbcClient.StatementSpec statement(JdbcClient jdbc, String sql) {
        return jdbc.sql(sql).params(arguments);
    }

    static String like(String value) {
        return "%" + value.strip().replace("!", "!!").replace("%", "!%").replace("_", "!_") + "%";
    }

    static String order(String sort, Map<String, String> columns, String tie) {
        if (sort == null || sort.isBlank()) return "update_time DESC," + tie + "id DESC";
        String[] parts = sort.split(",", -1);
        String column = columns.get(parts[0]);
        String direction = parts.length == 2 ? parts[1].toUpperCase(Locale.ROOT) : "ASC";
        if (column == null || parts.length > 2 || !("ASC".equals(direction) || "DESC".equals(direction))) {
            throw CatalogChecks.field("sort", "不支持该排序");
        }
        return column + " " + direction + "," + tie + "id " + direction;
    }

    static String exportSort(JsonNode node) {
        if (node == null || node.isNull()) return null;
        if (node.isTextual()) return node.asText();
        if (node.path("field").isTextual() && node.path("direction").isTextual()) {
            return node.path("field").asText() + "," + node.path("direction").asText();
        }
        throw CatalogChecks.field("sort", "请提供排序列和方向");
    }

    static String text(JsonNode node, String key) {
        var value = node == null ? null : node.get(key);
        if (value == null || value.isNull()) return null;
        if (!value.isTextual()) throw CatalogChecks.field(key, "请提供文本筛选值");
        return CatalogChecks.optional(value.asText());
    }

    static <E extends Enum<E>> E value(JsonNode node, String key, Class<E> type) {
        String value = text(node, key);
        try {
            return value == null ? null : Enum.valueOf(type, value);
        } catch (IllegalArgumentException failure) {
            throw CatalogChecks.field(key, "筛选值无效");
        }
    }

    static Long id(JsonNode node, String key) {
        String value = text(node, key);
        if (value == null) return null;
        try {
            if (value.matches("[1-9][0-9]{0,18}")) return Long.parseLong(value);
        } catch (NumberFormatException ignored) {
        }
        throw CatalogChecks.field(key, "请提供有效的十进制 ID");
    }
}
