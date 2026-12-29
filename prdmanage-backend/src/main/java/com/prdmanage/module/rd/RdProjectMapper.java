package com.prdmanage.module.rd;

import com.prdmanage.module.access.ObjectScopePolicy.SqlScope;
import com.prdmanage.module.rd.RdTypes.Project;
import com.prdmanage.module.rd.RdTypes.ProjectStatus;
import com.prdmanage.module.rd.RdTypes.ProjectWrite;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Repository;

@Repository
class RdProjectMapper {
    private static final String PROJECTION = """
            SELECT p.*,u.display_name AS manager_name,tree.archived,
                EXISTS(SELECT 1 FROM t_rd_project child
                       WHERE child.parent_id=p.id AND (tree.archived OR child.archived_at IS NULL)) AS has_children,
                (p.archived_at IS NOT NULL AND COALESCE(parent_tree.archived,0)=0) AS can_restore,
                (:mayEdit AND p.status='CLOSED' AND tree.archived=0
                        AND COALESCE(parent_tree.closed_path,0)=0) AS can_reopen,
                COALESCE(p.start_date>p.planned_end_date,FALSE) AS started_late
            """;
    private static final String BASIC_COUNTS = """
            ,0 AS task_count,0 AS completed_count,0 AS uncompleted_count,0 AS overdue_count,
             0 AS not_started_count,0 AS in_progress_count,0 AS on_hold_count,0 AS cancelled_count
            """;
    private static final String FROM = """
            FROM t_rd_project p JOIN project_tree tree ON tree.id=p.id
            LEFT JOIN project_tree parent_tree ON parent_tree.id=p.parent_id
            LEFT JOIN t_user u ON u.id=p.manager_id
            """;
    private static final String COUNTS = """
            JOIN LATERAL (
                SELECT %s
                FROM t_rd_task t WHERE t.project_id=p.id AND (%s)
            ) counts ON TRUE
            """;
    private final JdbcClient jdbc;

    RdProjectMapper(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    Optional<Project> find(long id) {
        return jdbc.sql(RdQueries.PROJECT_TREE_WITH_STATUS + PROJECTION + BASIC_COUNTS + FROM + " WHERE p.id=:id")
                .param("id", id).param("mayEdit", false).query(Project.class).optional();
    }

    Optional<Project> find(long id, SqlScope taskScope, LocalDate businessDate, boolean mayEdit) {
        return jdbc.sql(progressSql(taskScope) + " WHERE p.id=:id")
                .param("id", id).param("mayEdit", mayEdit).param("businessDate", businessDate).params(taskScope.parameters())
                .query(Project.class).optional();
    }

    int count(RdQueries query) {
        return query.bind(jdbc, RdQueries.PROJECT_TREE_WITH_STATUS + "SELECT COUNT(*) " + FROM + query.whereSql())
                .query(Integer.class).single();
    }

    List<Project> list(RdQueries query, String order, long offset, int limit, SqlScope taskScope,
                       LocalDate businessDate, boolean mayEdit) {
        SqlScope scope = RdQueries.prefixedScope(taskScope, "projectTask_");
        return query.bind(jdbc, progressSql(scope) + query.whereSql()
                        + " ORDER BY " + order + " LIMIT :limit OFFSET :offset")
                .param("limit", limit).param("offset", offset).param("businessDate", businessDate)
                .param("mayEdit", mayEdit).params(scope.parameters()).query(Project.class).list();
    }

    private static String progressSql(SqlScope taskScope) {
        return RdQueries.PROJECT_TREE_WITH_STATUS + PROJECTION + ",counts.* " + FROM
                + COUNTS.formatted(RdTaskSql.PROGRESS_COUNTS, taskScope.predicate());
    }

    long insert(String number, ProjectWrite input, Long manager, LocalDateTime now) {
        var key = new GeneratedKeyHolder();
        fields("""
                INSERT INTO t_rd_project(project_no,name,parent_id,manager_id,project_type,development_type,
                      project_size,status,planned_end_date,description,create_time,update_time)
                VALUES (:number,:name,:parentId,:manager,:type,:development,:size,'NOT_STARTED',
                        :plannedEnd,:description,:now,:now)
                """, input, manager, now).param("number", number).param("parentId", input.parentId())
                .update(key, "id");
        return key.getKey().longValue();
    }

    void update(long id, ProjectWrite input, Long manager, LocalDateTime now) {
        RdChecks.updated(fields("""
                UPDATE t_rd_project SET name=:name,manager_id=:manager,project_type=:type,
                  development_type=:development,project_size=:size,planned_end_date=:plannedEnd,
                  description=:description,update_time=:now,version=version+1
                WHERE id=:id AND version=:version
                """, input, manager, now).param("id", id).param("version", input.version()).update());
    }

    private JdbcClient.StatementSpec fields(String sql, ProjectWrite input, Long manager, LocalDateTime now) {
        return jdbc.sql(sql).param("name", input.name().strip()).param("manager", manager)
                .param("type", input.projectType().name()).param("development", input.developmentType().name())
                .param("size", input.projectSize().name()).param("plannedEnd", input.plannedEndDate())
                .param("description", RdChecks.text(input.description(), "description")).param("now", now);
    }

    void move(long id, Long parentId, long version, LocalDateTime now) {
        RdChecks.updated(jdbc.sql("""
                UPDATE t_rd_project SET parent_id=:parent,update_time=:now,version=version+1
                WHERE id=:id AND version=:version
                """).param("id", id).param("parent", parentId).param("version", version).param("now", now).update());
    }

    void status(long id, long version, ProjectStatus status, LocalDate start, LocalDate end, LocalDateTime now) {
        RdChecks.updated(jdbc.sql("""
                UPDATE t_rd_project SET status=:status,start_date=:start,actual_end_date=:end,
                         update_time=:now,version=version+1 WHERE id=:id AND version=:version
                """).param("id", id).param("version", version).param("status", status.name())
                .param("start", start).param("end", end).param("now", now).update());
    }

    void archive(long id, long version, Long archivedBy, LocalDateTime now) {
        RdChecks.updated(jdbc.sql("""
                UPDATE t_rd_project SET archived_by=:actor,archived_at=:archiveTime,update_time=:now,
                         version=version+1 WHERE id=:id AND version=:version
                """).param("id", id).param("version", version).param("actor", archivedBy)
                .param("archiveTime", archivedBy == null ? null : now).param("now", now).update());
    }

    void delete(long id, long version) {
        RdChecks.updated(jdbc.sql("DELETE FROM t_rd_project WHERE id=:id AND version=:version")
                .param("id", id).param("version", version).update());
    }

    boolean openChildren(long id) {
        return exists("t_rd_project", "parent_id", " AND status<>'CLOSED'", id);
    }

    boolean openTasks(long id) {
        return exists("t_rd_task", "project_id", " AND status IN ('NOT_STARTED','IN_PROGRESS','ON_HOLD')", id);
    }

    boolean hasChildProjects(long id) {
        return exists("t_rd_project", "parent_id", "", id);
    }

    boolean lockOaDependencies(long projectId) {
        // The project tree is locked first. Lock both reference sets before the first UPDATE.
        return lockLinks("t_issue", "t_issue_oa_source", "issue_id", projectId)
                || lockLinks("t_presales_support", "t_presales_oa_source", "support_id", projectId);
    }

    private boolean lockLinks(String table, String sources, String key, long projectId) {
        return jdbc.sql("""
                SELECT src.%s IS NOT NULL FROM %s item
                LEFT JOIN %s src ON src.%s=item.id
                WHERE item.rd_project_id=:project ORDER BY item.id FOR UPDATE
                """.formatted(key, table, sources, key)).param("project", projectId)
                .query(Boolean.class).list().contains(true);
    }

    int unlinkIssues(long projectId, LocalDateTime now) {
        return unlink("t_issue", projectId, now);
    }

    int unlinkPresales(long projectId, LocalDateTime now) {
        return unlink("t_presales_support", projectId, now);
    }

    private int unlink(String table, long projectId, LocalDateTime now) {
        var ids = jdbc.sql("SELECT id FROM " + table + " WHERE rd_project_id=:project ORDER BY id FOR UPDATE")
                .param("project", projectId).query(Long.class).list();
        if (ids.isEmpty()) return 0;
        return jdbc.sql("UPDATE " + table + " " + """
                SET rd_project_id=NULL, version=version+1, update_time=:now WHERE id IN (:ids)
                """).param("now", now).param("ids", ids).update();
    }

    private boolean exists(String table, String column, String condition, long id) {
        return jdbc.sql("SELECT 1 FROM " + table + " WHERE " + column + "=:id" + condition + " LIMIT 1 FOR SHARE")
                .param("id", id).query(Integer.class).optional().isPresent();
    }

    List<Long> preferredUsers(long id) {
        return jdbc.sql("""
                SELECT manager_id AS user_id FROM t_rd_project WHERE id=:id AND manager_id IS NOT NULL
                UNION SELECT user_id FROM t_rd_project_member WHERE project_id=:id ORDER BY user_id
                """).param("id", id).query(Long.class).list();
    }
}
