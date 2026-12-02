package com.prdmanage.module.overview;

import static com.prdmanage.module.overview.OverviewTypes.ProjectType.*;

import com.prdmanage.common.ApiException;
import com.prdmanage.common.CurrentUser;
import com.prdmanage.module.access.ObjectAccessService;
import com.prdmanage.module.access.ObjectKey;
import com.prdmanage.module.access.TargetType;
import com.prdmanage.module.overview.OverviewTypes.ProjectQuery;
import com.prdmanage.module.overview.OverviewTypes.ProjectType;
import com.prdmanage.module.system.permission.PermissionService;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;

final class OverviewQuery {
    private static final String TREES = """
            WITH RECURSIVE tree AS (
              SELECT id, CAST(archived_at IS NOT NULL AS UNSIGNED) AS archived
              FROM t_rd_project WHERE parent_id IS NULL
              UNION ALL
              SELECT p.id, (t.archived OR p.archived_at IS NOT NULL)
              FROM t_rd_project p JOIN tree t ON p.parent_id=t.id
            )
            """;
    private final ObjectAccessService access;
    private final CurrentUser user;
    private final Map<String, Object> parameters = new HashMap<>();

    OverviewQuery(ObjectAccessService access, CurrentUser user) {
        this.access = access;
        this.user = user;
    }

    String projects(ProjectQuery filter) {
        return TREES + """
                , visible_rd_projects AS (
                  SELECT p.*, tree.archived FROM t_rd_project p JOIN tree ON tree.id=p.id WHERE %s
                ), rd_projects AS (
                  SELECT * FROM visible_rd_projects p WHERE p.archived=0%s
                ), visible_integration_projects AS (
                  SELECT p.* FROM t_integration_project p WHERE %s
                ), integration_projects AS (
                  SELECT * FROM visible_integration_projects p WHERE p.archived_at IS NULL%s
                )
                """.formatted(scope(TargetType.RD_PROJECT, "p"), selected(filter, RD_PROJECT),
                        scope(TargetType.INTEGRATION_PROJECT, "p"), selected(filter, INTEGRATION_PROJECT));
    }

    private String selected(ProjectQuery filter, ProjectType type) {
        if (filter == null || filter.projectId() == null) return "";
        if (filter.projectType() != type) return " AND 1=0";
        put("projectId", filter.projectId());
        return " AND p.id=:projectId";
    }

    String scope(TargetType type, String alias) {
        var condition = access.scope(user, type, alias);
        String predicate = condition.predicate();
        for (var entry : condition.parameters().entrySet()) {
            String key = "scope_" + type.name() + "_" + alias + "_" + entry.getKey();
            predicate = predicate.replaceAll(":" + Pattern.quote(entry.getKey()) + "\\b", ":" + key);
            parameters.put(key, entry.getValue());
        }
        return "(" + predicate + ")";
    }

    OverviewQuery put(String parameter, Object value) {
        parameters.put(parameter, value);
        return this;
    }

    JdbcClient.StatementSpec bind(JdbcClient jdbc, String sql) {
        return jdbc.sql(sql).params(parameters);
    }

    static Page page(Integer num, Integer size) {
        int n = num == null ? 1 : num;
        int s = size == null ? 10 : size;
        if (n < 1 || !List.of(10, 20, 50, 100).contains(s)) {
            throw invalid("页码或每页记录数无效");
        }
        return new Page(n, s);
    }

    static ApiException invalid(String message) {
        return new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "VALIDATION_FAILED", message);
    }

    static void requireView(PermissionService permissions, CurrentUser actor, String module, String label) {
        if (!permissions.hasAction(actor, module, "VIEW")) {
            throw new ApiException(HttpStatus.FORBIDDEN, "OPERATION_FORBIDDEN", "无" + label + "查看权限");
        }
    }

    static void requireProject(ObjectAccessService access, CurrentUser actor, ProjectQuery project) {
        ProjectType type = project.projectType();
        Long id = project.projectId();
        if ((type == null) != (id == null) || id != null && id < 1) {
            throw invalid("项目类型和 ID 须同时提供");
        }
        if (id != null && access.requireReadable(actor, new ObjectKey(TargetType.valueOf(type.name()), id)).archived()) {
            throw new ApiException(HttpStatus.NOT_FOUND, "RESOURCE_NOT_FOUND", "项目不可用");
        }
    }

    static String like(String q) {
        return "%" + q.strip().replace("!", "!!").replace("%", "!%").replace("_", "!_") + "%";
    }

    record Page(int num, int size) {
        long offset() { return (num - 1L) * size; }
    }
}
