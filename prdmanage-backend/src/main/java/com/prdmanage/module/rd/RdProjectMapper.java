package com.prdmanage.module.rd;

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
                COALESCE(p.start_date>p.planned_end_date,FALSE) AS started_late
            """;
    private static final String FROM = """
            FROM t_rd_project p JOIN project_tree tree ON tree.id=p.id
            LEFT JOIN project_tree parent_tree ON parent_tree.id=p.parent_id
            LEFT JOIN t_user u ON u.id=p.manager_id
            """;
    private final JdbcClient jdbc;

    RdProjectMapper(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    Optional<Project> find(long id) {
        return jdbc.sql(RdQueries.PROJECT_TREE + PROJECTION + FROM + " WHERE p.id=:id")
                .param("id", id).query(Project.class).optional();
    }

    int count(RdQueries query) {
        return query.bind(jdbc, RdQueries.PROJECT_TREE + "SELECT COUNT(*) " + FROM + query.whereSql())
                .query(Integer.class).single();
    }

    List<Project> list(RdQueries query, String order, long offset, int limit) {
        return query.bind(jdbc, RdQueries.PROJECT_TREE + PROJECTION + FROM + query.whereSql()
                        + " ORDER BY " + order + " LIMIT :limit OFFSET :offset")
                .param("limit", limit).param("offset", offset).query(Project.class).list();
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
        return exists("t_rd_task", "project_id", " AND status IN ('NOT_STARTED','IN_PROGRESS')", id);
    }

    boolean hasDependency(long id) {
        return exists("t_rd_project", "parent_id", "", id)
                || exists("t_rd_project_member", "project_id", "", id)
                || exists("t_rd_task_package", "project_id", "", id)
                || exists("t_issue", "rd_project_id", "", id)
                || exists("t_presales_support", "rd_project_id", "", id)
                || exists("t_rd_task", "project_id", "", id);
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
