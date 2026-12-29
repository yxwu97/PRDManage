package com.prdmanage.module.analytics;

import static com.prdmanage.module.analytics.AnalyticsTypes.*;

import com.prdmanage.common.CurrentUser;
import com.prdmanage.module.access.ObjectAccessService;
import com.prdmanage.module.access.TargetType;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class AnalyticsMapper {
    private static final String PROJECT_TREE = """
            WITH RECURSIVE project_tree AS (
                SELECT id, CAST(archived_at IS NOT NULL AS UNSIGNED) AS archived
                FROM t_rd_project WHERE parent_id IS NULL
                UNION ALL
                SELECT p.id, (tree.archived OR p.archived_at IS NOT NULL)
                FROM t_rd_project p JOIN project_tree tree ON tree.id=p.parent_id
            )
            """;
    private static final String RANKING = """
            SELECT o.id AS target_id, o.%s AS target_no, o.name AS target_name,
                   %s AS secondary_label, %s AS archived_or_disabled,
                   COUNT(*) AS total_count,
                   COUNT(CASE WHEN i.proposed_on BETWEEN :lastYearFrom AND :today THEN 1 END) AS last_year_count,
                   COUNT(CASE WHEN i.proposed_on BETWEEN :last3MonthsFrom AND :today THEN 1 END) AS last_3_months_count
            FROM %s i JOIN %s o ON o.id=i.%s %s
            WHERE %s AND %s
            GROUP BY target_id,target_no,target_name,secondary_label,archived_or_disabled
            HAVING %s>0
            ORDER BY %s,target_id ASC
            LIMIT 10
            """;

    private final JdbcClient jdbc;
    private final ObjectAccessService access;

    AnalyticsMapper(JdbcClient jdbc, ObjectAccessService access) {
        this.jdbc = jdbc;
        this.access = access;
    }

    List<RankingRow> rank(CurrentUser actor, Subject subject, TargetType type, RankingSort sort, LocalDate today,
                          LocalDate lastYearFrom, LocalDate last3MonthsFrom) {
        var source = Source.valueOf(type.name());
        Map<String, Object> parameters = new HashMap<>();
        parameters.put("today", today);
        parameters.put("lastYearFrom", lastYearFrom);
        parameters.put("last3MonthsFrom", last3MonthsFrom);
        String subjectScope = scope(actor, subject.type, "i", parameters);
        String targetScope = scope(actor, type, "o", parameters);
        String join = extraJoin(actor, type, parameters);
        String query = RANKING.formatted(source.numberColumn, source.label, source.inactive, subject.table,
                source.table, source.link, join, subjectScope, targetScope, sort.column, sort.order);
        String sql = type == TargetType.RD_PROJECT ? PROJECT_TREE + query : query;
        return jdbc.sql(sql).params(parameters).query((row, index) -> new RankingRow(
                row.getLong("target_id"), row.getString("target_no"), row.getString("target_name"),
                row.getString("secondary_label"), row.getBoolean("archived_or_disabled"),
                row.getInt("total_count"), row.getInt("last_year_count"), row.getInt("last_3_months_count"))).list();
    }

    List<Integer> presalesYears(CurrentUser actor) {
        Map<String, Object> parameters = new HashMap<>();
        String predicate = scope(actor, TargetType.PRESALES_SUPPORT, "i", parameters);
        return jdbc.sql("SELECT DISTINCT YEAR(i.proposed_on) FROM t_presales_support i WHERE " + predicate)
                .params(parameters).query(Integer.class).list();
    }

    List<MonthlyPresalesCount> presalesCounts(CurrentUser actor, int volumeFrom, int volumeYear,
                                             int statusFrom, int statusYear) {
        Map<String, Object> parameters = new HashMap<>();
        String predicate = scope(actor, TargetType.PRESALES_SUPPORT, "i", parameters);
        return jdbc.sql("""
                SELECT YEAR(i.proposed_on) AS period_year, MONTH(i.proposed_on) AS period_month,
                       i.status, COUNT(*) AS total_count
                FROM t_presales_support i
                WHERE %s AND (i.proposed_on BETWEEN :volumeFrom AND :volumeTo
                            OR i.proposed_on BETWEEN :statusFrom AND :statusTo)
                GROUP BY period_year, period_month, i.status
                """.formatted(predicate)).params(parameters)
                .param("volumeFrom", LocalDate.of(Math.max(1000, volumeFrom), 1, 1))
                .param("volumeTo", LocalDate.of(volumeYear, 12, 31))
                .param("statusFrom", LocalDate.of(Math.max(1000, statusFrom), 1, 1))
                .param("statusTo", LocalDate.of(statusYear, 12, 31))
                .query((row, index) -> new MonthlyPresalesCount(
                        YearMonth.of(row.getInt("period_year"), row.getInt("period_month")),
                        row.getString("status"), row.getInt("total_count"))).list();
    }

    private String extraJoin(CurrentUser actor, TargetType type, Map<String, Object> parameters) {
        return switch (type) {
            case RD_PROJECT -> "JOIN project_tree tree ON tree.id=o.id";
            case DEVICE_MODEL -> "LEFT JOIN t_product parent ON parent.id=o.product_id AND "
                    + scope(actor, TargetType.HARDWARE_PRODUCT, "parent", parameters);
            default -> "";
        };
    }

    private String scope(CurrentUser actor, TargetType type, String alias, Map<String, Object> parameters) {
        var scope = access.scope(actor, type, alias);
        String predicate = scope.predicate();
        for (var entry : scope.parameters().entrySet()) {
            String key = "scope_" + alias + "_" + entry.getKey();
            predicate = predicate.replaceAll(":" + Pattern.quote(entry.getKey()) + "\\b", ":" + key);
            parameters.put(key, entry.getValue());
        }
        return "(" + predicate + ")" + (type == TargetType.PRESALES_SUPPORT
                ? " AND " + alias + ".workflow_type='SER01'" : "");
    }

    enum Subject {
        ISSUE("t_issue", TargetType.ISSUE),
        PRESALES_SUPPORT("t_presales_support", TargetType.PRESALES_SUPPORT);

        private final String table;
        private final TargetType type;

        Subject(String table, TargetType type) {
            this.table = table;
            this.type = type;
        }
    }

    private enum Source {
        INTEGRATION_PROJECT("t_integration_project", "integration_project_id", "project_no", """
                CASE o.project_type WHEN 'LIBRARY' THEN '图书馆' WHEN 'ARCHIVE' THEN '档案馆'
                    WHEN 'FIXED_ASSET' THEN '固定资产' ELSE '其他' END
                """, "o.archived_at IS NOT NULL"),
        RD_PROJECT("t_rd_project", "rd_project_id", "project_no",
                "CASE o.project_type WHEN 'HARDWARE' THEN '硬件研发' ELSE '软件研发' END", "tree.archived"),
        HARDWARE_PRODUCT("t_product", "product_id", "product_no", "'硬件产品'", "o.status='DISABLED'"),
        SOFTWARE_PRODUCT("t_software_product", "software_product_id", "product_no", "'软件产品'", "o.status='DISABLED'"),
        DEVICE_MODEL("t_device_model", "device_model_id", "model_no", "parent.name",
                "o.status IN ('END_OF_PRODUCTION','OFF_SALE')");

        private final String table;
        private final String link;
        private final String numberColumn;
        private final String label;
        private final String inactive;

        Source(String table, String link, String numberColumn, String label, String inactive) {
            this.table = table;
            this.link = link;
            this.numberColumn = numberColumn;
            this.label = label;
            this.inactive = inactive;
        }
    }
}
