package com.prdmanage.module.rd;

import com.fasterxml.jackson.databind.JsonNode;
import com.prdmanage.module.access.ObjectScopePolicy.SqlScope;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.jdbc.core.simple.JdbcClient;

public final class RdQueries {
    private static final Pattern SQL_PARAMETER = Pattern.compile(":([a-zA-Z][a-zA-Z0-9_]*)");
    // Historical performance snapshots contain the hierarchy and archive time only.
    public static final String PROJECT_TREE = """
            WITH RECURSIVE project_tree AS (
              SELECT id, CAST(archived_at IS NOT NULL AS UNSIGNED) AS archived
                FROM t_rd_project WHERE parent_id IS NULL
              UNION ALL
              SELECT p.id, (tree.archived OR p.archived_at IS NOT NULL)
                FROM t_rd_project p JOIN project_tree tree ON tree.id=p.parent_id
            )
            """;

    static final String PROJECT_TREE_WITH_STATUS = """
            WITH RECURSIVE project_tree AS (
              SELECT id, CAST(archived_at IS NOT NULL AS UNSIGNED) AS archived,
                     CAST(status='CLOSED' AS UNSIGNED) AS closed_path
                FROM t_rd_project WHERE parent_id IS NULL
              UNION ALL
              SELECT p.id, (tree.archived OR p.archived_at IS NOT NULL),
                     (tree.closed_path OR p.status='CLOSED')
                FROM t_rd_project p JOIN project_tree tree ON tree.id=p.parent_id
            )
            """;

    private final List<String> conditions = new ArrayList<>();
    private final Map<String, Object> parameters = new LinkedHashMap<>();
    private String projectVisibility = "1=1";
    private String sourceVisibility = "1=1";

    RdQueries() {
    }

    void where(String condition) {
        conditions.add(condition);
    }

    void where(String condition, String parameter, Object value) {
        where(condition);
        parameters.put(parameter, value);
    }

    void scope(SqlScope scope) {
        where("(" + scope.predicate() + ")");
        parameters.putAll(scope.parameters());
    }

    void projectVisible(SqlScope scope) {
        scope = prefixedScope(scope, "projFilter_");
        projectVisibility = scope.predicate();
        parameters.putAll(scope.parameters());
    }

    void sourceVisible(SqlScope scope) {
        scope = prefixedScope(scope, "issueFilter_");
        sourceVisibility = scope.predicate();
        parameters.putAll(scope.parameters());
    }

    void wherePrefixedScope(SqlScope scope, String prefix) {
        scope(prefixedScope(scope, prefix));
    }

    static SqlScope prefixedScope(SqlScope scope, String prefix) {
        if (scope.parameters().isEmpty()) return scope;
        Map<String, Object> namespaced = new LinkedHashMap<>();
        scope.parameters().forEach((name, value) -> namespaced.put(prefix + name, value));
        String predicate = SQL_PARAMETER.matcher(scope.predicate()).replaceAll(parameter -> {
            String name = parameter.group(1);
            return Matcher.quoteReplacement(":" + (scope.parameters().containsKey(name) ? prefix : "") + name);
        });
        return new SqlScope(predicate, namespaced);
    }

    String projectVisibility() { return projectVisibility; }

    String sourceVisibility() { return sourceVisibility; }

    String whereSql() {
        return conditions.isEmpty() ? "" : " WHERE " + String.join(" AND ", conditions);
    }

    JdbcClient.StatementSpec bind(JdbcClient jdbc, String sql) {
        return jdbc.sql(sql).params(parameters);
    }

    static String like(String value) {
        return "%" + value.strip().replace("!", "!!").replace("%", "!%").replace("_", "!_") + "%";
    }

    static long offset(int pageNum, int pageSize) {
        if (pageNum < 1) {
            throw RdChecks.field("pageNum", "页码必须大于零");
        }
        if (!List.of(10, 20, 50, 100).contains(pageSize)) {
            throw RdChecks.field("pageSize", "每页数量仅允许 10、20、50、100");
        }
        return (pageNum - 1L) * pageSize;
    }

    static String order(String sort, Map<String, String> columns, String alias) {
        if (sort == null || sort.isBlank()) {
            return alias + ".update_time DESC," + alias + ".id DESC";
        }
        String[] parts = sort.split(",", -1);
        if (parts.length > 2 || !columns.containsKey(parts[0])) {
            throw RdChecks.field("sort", "不支持该排序列");
        }
        String direction = parts.length == 1 ? "ASC" : parts[1].toUpperCase(java.util.Locale.ROOT);
        if (!List.of("ASC", "DESC").contains(direction)) {
            throw RdChecks.field("sort", "不支持该排序方向");
        }
        return columns.get(parts[0]) + " " + direction + "," + alias + ".id " + direction;
    }

    static String exportSort(JsonNode node) {
        if (node == null || node.isNull()) {
            return null;
        }
        if (node.isTextual()) {
            return node.textValue();
        }
        if (node.isObject() && node.path("field").isTextual() && node.path("direction").isTextual()) {
            return node.path("field").asText() + "," + node.path("direction").asText();
        }
        throw RdChecks.field("sort", "请提供排序列和方向");
    }

    static String text(JsonNode json, String field) {
        JsonNode value = json == null ? null : json.get(field);
        if (value == null || value.isNull()) {
            return null;
        }
        if (!value.isTextual()) {
            throw RdChecks.field(field, "请提供文本筛选值");
        }
        return value.textValue().isBlank() ? null : value.textValue();
    }

    static <E extends Enum<E>> E enumValue(JsonNode json, String field, Class<E> type) {
        String value = text(json, field);
        if (value == null) {
            return null;
        }
        try {
            return Enum.valueOf(type, value);
        } catch (IllegalArgumentException ignored) {
            throw RdChecks.field(field, "不支持该筛选值");
        }
    }

    static LocalDate date(JsonNode json, String field) {
        String value = text(json, field);
        try {
            return value == null ? null : LocalDate.parse(value);
        } catch (DateTimeParseException ignored) {
            throw RdChecks.field(field, "请提供 yyyy-MM-dd 日期");
        }
    }

    static Long id(JsonNode json, String field) {
        return RdChecks.optionalId(json == null ? null : json.get(field), null, field);
    }

    static boolean flag(JsonNode json, String field) {
        JsonNode value = json == null ? null : json.get(field);
        if (value == null || value.isNull()) {
            return false;
        }
        if (!value.isBoolean()) {
            throw RdChecks.field(field, "请提供布尔筛选值");
        }
        return value.booleanValue();
    }
}
