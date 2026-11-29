package com.prdmanage.module.integration;

import com.fasterxml.jackson.databind.JsonNode;
import com.prdmanage.module.access.ObjectScopePolicy.SqlScope;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;
import org.springframework.jdbc.core.simple.JdbcClient;

final class IntegrationQuery {
    private final Map<String, Object> arguments = new LinkedHashMap<>();
    private final StringBuilder predicates = new StringBuilder(" WHERE 1=1");

    void scope(SqlScope scope, String prefix) {
        String clause = scope.predicate();
        for (var entry : scope.parameters().entrySet()) {
            String old = entry.getKey();
            String key = prefix + old;
            clause = clause.replaceAll(":" + Pattern.quote(old) + "\\b", ":" + key);
            arguments.put(key, entry.getValue());
        }
        where("(" + clause + ")");
    }

    void where(String condition) {
        predicates.append(" AND ").append(condition);
    }

    void where(String condition, String parameter, Object value) {
        where(condition);
        arguments.put(parameter, value);
    }

    JdbcClient.StatementSpec bind(JdbcClient jdbc, String sql) {
        return jdbc.sql(sql).params(arguments);
    }

    String where() {
        return predicates.toString();
    }

    static String like(String text) {
        return "%" + text.strip().replace("!", "!!").replace("%", "!%").replace("_", "!_") + "%";
    }

    static String sort(String sort, Map<String, String> columns, String alias) {
        if (sort == null || sort.isBlank()) return alias + ".update_time DESC," + alias + ".id DESC";
        String[] terms = sort.split(",", -1);
        String column = columns.get(terms[0]);
        String direction = terms.length == 2 ? terms[1].toUpperCase(Locale.ROOT) : "ASC";
        if (column == null || terms.length > 2 || !("ASC".equals(direction) || "DESC".equals(direction))) {
            throw IntegrationChecks.field("sort", "不支持该排序");
        }
        return column + " " + direction + "," + alias + ".id " + direction;
    }

    static String text(JsonNode input, String key) {
        JsonNode value = input == null ? null : input.get(key);
        if (value == null || value.isNull()) return null;
        if (!value.isTextual()) throw IntegrationChecks.field(key, "请提供文本筛选值");
        return IntegrationChecks.optional(value.asText());
    }

    static <E extends Enum<E>> E enumValue(JsonNode input, String key, Class<E> type) {
        String value = text(input, key);
        try {
            return value == null ? null : Enum.valueOf(type, value);
        } catch (IllegalArgumentException failure) {
            throw IntegrationChecks.field(key, "筛选值无效");
        }
    }

    static String exportSort(JsonNode node) {
        if (node == null || node.isNull()) return null;
        if (node.isTextual()) return node.asText();
        if (node.path("field").isTextual() && node.path("direction").isTextual()) {
            return node.path("field").asText() + "," + node.path("direction").asText();
        }
        throw IntegrationChecks.field("sort", "请提供有效的排序条件");
    }
}
