package com.prdmanage.module.access;

import com.prdmanage.common.ApiException;
import com.prdmanage.common.CurrentUser;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

@Component
public class CollaborationTargets {

    private static final String PROJECT_TREE = """
            WITH RECURSIVE project_tree AS (
                SELECT id, CAST(archived_at IS NOT NULL AS UNSIGNED) AS archived
                FROM t_rd_project WHERE parent_id IS NULL
                UNION ALL
                SELECT p.id, (tree.archived OR p.archived_at IS NOT NULL)
                FROM t_rd_project p JOIN project_tree tree ON tree.id=p.parent_id
            ),
            """;
    private static final String SELECT_TARGET = """
            SELECT '%s' AS target_type, source.id AS target_id, '%s' AS object_type,
                   %s AS name, %s AS number, %s AS read_only,
                   CONCAT('%s/',source.id) AS detail_path, source.update_time
            FROM %s source %s WHERE (%s)
            """;

    private final ObjectAccessService access;

    CollaborationTargets(ObjectAccessService access) {
        this.access = access;
    }

    public enum Purpose { COMMENT, DOCUMENT }

    public Selection select(CurrentUser actor, String objectType, TargetType exactType, Long targetId, String keyword,
                            Purpose purpose) {
        var sources = Arrays.stream(Source.values())
                .filter(source -> source.matches(objectType, exactType))
                .filter(source -> purpose != Purpose.DOCUMENT || source.targetType().supportsDocuments()).toList();
        if (sources.isEmpty()) {
            throw invalid("objectType");
        }
        if (targetId != null && (targetId <= 0 || exactType == null)) {
            throw invalid("targetId");
        }
        var parameters = new LinkedHashMap<String, Object>();
        if (targetId != null) parameters.put("collaborationId", targetId);
        if (keyword != null && !keyword.isBlank()) parameters.put("collaborationKeyword", like(keyword));
        var branches = sources.stream().map(source -> branch(actor, source, purpose, parameters)).toList();
        String cte = needsProjectTree(sources) ? PROJECT_TREE : "WITH ";
        return new Selection(cte + "visible_targets AS (" + String.join(" UNION ALL ", branches) + ") ", parameters);
    }

    private String branch(CurrentUser actor, Source source, Purpose purpose, Map<String, Object> parameters) {
        var scope = access.scope(actor, source.targetType(), "source");
        String predicate = scope.predicate();
        for (var entry : scope.parameters().entrySet()) {
            String key = "collaboration_" + source.name() + "_" + entry.getKey();
            predicate = predicate.replaceAll(":" + Pattern.quote(entry.getKey()) + "\\b", ":" + key);
            parameters.put(key, entry.getValue());
        }
        String readOnly = source.archived;
        if (purpose == Purpose.DOCUMENT) {
            readOnly = switch (source) {
                case ISSUE -> "EXISTS (SELECT 1 FROM t_issue_oa_source oa WHERE oa.issue_id=source.id)";
                case PRESALES_SUPPORT -> "EXISTS (SELECT 1 FROM t_presales_oa_source oa WHERE oa.support_id=source.id)";
                default -> readOnly;
            };
        }
        String branch = SELECT_TARGET.formatted(source.name(), source.group, source.nameExpression(), source.numberExpression(),
                readOnly, source.path, source.table, source.joins, predicate);
        if (source == Source.PRESALES_SUPPORT) {
            branch = branch.replace("source.id) AS detail_path",
                    "source.id,IF(source.workflow_type='SER01','',CONCAT('?workflowType=',source.workflow_type))) AS detail_path");
        }
        if (parameters.containsKey("collaborationId")) branch += " AND source.id=:collaborationId";
        if (parameters.containsKey("collaborationKeyword")) {
            branch += " AND (%s LIKE :collaborationKeyword ESCAPE '!' OR %s LIKE :collaborationKeyword ESCAPE '!')"
                    .formatted(source.nameExpression(), source.numberExpression());
        }
        return branch;
    }

    private static boolean needsProjectTree(List<Source> sources) {
        return sources.contains(Source.RD_PROJECT) || sources.contains(Source.RD_TASK);
    }

    private static ApiException invalid(String field) {
        return new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "VALIDATION_FAILED",
                "对象筛选无效", Map.of("fieldErrors", Map.of(field, "请指定有效的对象类型或对象编号")), null);
    }

    public static String like(String value) {
        return "%" + value.strip().replace("!", "!!").replace("%", "!%").replace("_", "!_") + "%";
    }

    public record Selection(String cte, Map<String, Object> parameters) {
        public Selection {
            parameters = Map.copyOf(parameters);
        }
    }

    private enum Source {
        RD_PROJECT("RD_PROJECT", "t_rd_project", "name", "project_no", "/rd-projects",
                "JOIN project_tree tree ON tree.id=source.id", "tree.archived"),
        RD_TASK("TASK", "t_rd_task", "name", "task_no", "/tasks",
                "JOIN project_tree tree ON tree.id=source.project_id", "tree.archived"),
        INTEGRATION_PROJECT("INTEGRATION_PROJECT", "t_integration_project", "name", "project_no", "/integration-projects",
                "", "(source.archived_at IS NOT NULL)"),
        INTEGRATION_TASK("TASK", "t_integration_task", "name", "task_no", "/integration-tasks",
                "JOIN t_integration_project parent ON parent.id=source.project_id", "(parent.archived_at IS NOT NULL)"),
        ISSUE("ISSUE", "t_issue", "title", "issue_no", "/issues", "", "FALSE"),
        PRESALES_SUPPORT("PRESALES_SUPPORT", "t_presales_support", "title", "support_no", "/presales-supports", "", "FALSE"),
        HARDWARE_PRODUCT("PRODUCT", "t_product", "name", "product_no", "/products/hardware", "", "FALSE"),
        SOFTWARE_PRODUCT("PRODUCT", "t_software_product", "name", "product_no", "/software-products", "", "FALSE"),
        DEVICE_MODEL("DEVICE_MODEL", "t_device_model", "name", "model_no", "/device-models", "", "FALSE"),
        PERFORMANCE_ADJUSTMENT("PERFORMANCE_ADJUSTMENT", "t_performance_adjustment", null, null,
                "/performance-adjustments", "JOIN t_user adj_user ON adj_user.id=source.user_id",
                "EXISTS (SELECT 1 FROM t_review_cutover WHERE id=1 AND state<>'DISABLED')");

        private final String group;
        private final String table;
        private final String nameColumn;
        private final String numberColumn;
        private final String path;
        private final String joins;
        private final String archived;

        Source(String group, String table, String nameColumn, String numberColumn, String path,
               String joins, String archived) {
            this.group = group;
            this.table = table;
            this.nameColumn = nameColumn;
            this.numberColumn = numberColumn;
            this.path = path;
            this.joins = joins;
            this.archived = archived;
        }

        boolean matches(String objectType, TargetType exact) {
            return (exact == null || exact.name().equals(name()))
                    && (objectType == null || objectType.isBlank() || name().equals(objectType) || group.equals(objectType));
        }

        TargetType targetType() {
            return TargetType.valueOf(name());
        }

        String nameExpression() {
            return this == PERFORMANCE_ADJUSTMENT
                    ? "CONCAT(INSERT(source.assessment_month,5,0,'-'),' · ',adj_user.display_name)"
                    : "source." + nameColumn;
        }

        String numberExpression() {
            return this == PERFORMANCE_ADJUSTMENT ? "CAST(source.id AS CHAR)" : "source." + numberColumn;
        }
    }
}
