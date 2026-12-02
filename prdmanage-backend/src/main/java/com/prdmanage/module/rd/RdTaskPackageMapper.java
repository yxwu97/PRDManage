package com.prdmanage.module.rd;

import com.prdmanage.module.access.ObjectScopePolicy.SqlScope;
import com.prdmanage.module.rd.RdTypes.PackageWrite;
import com.prdmanage.module.rd.RdTypes.TaskPackage;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Repository;

@Repository
class RdTaskPackageMapper {
    private static final String PROJECTION = """
            SELECT pack.*, u.display_name AS issued_by_name, proj.name AS project_name, proj.project_no, tree.archived,
                   counts.*
            """;
    private static final String FROM = """
            FROM t_rd_task_package pack JOIN t_rd_project proj ON proj.id=pack.project_id
            JOIN project_tree tree ON tree.id=proj.id
            """;
    private static final String COUNTS = """
            JOIN t_user u ON u.id=pack.issued_by
            JOIN LATERAL (
                SELECT %s
                FROM t_rd_task t WHERE t.project_id=pack.project_id AND t.package_id=pack.id AND (%s)
            ) counts ON TRUE
            """;
    private static final String SELECT = RdQueries.PROJECT_TREE + PROJECTION + FROM;
    private static final String ORDER = " ORDER BY pack.update_time DESC,pack.id DESC";
    private final JdbcClient jdbc;

    RdTaskPackageMapper(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    List<TaskPackage> list(RdQueries filters, long offset, int limit, SqlScope taskScope) {
        SqlScope scope = RdQueries.prefixedScope(taskScope, "packageTask_");
        return filters.bind(jdbc, scopedSelect(scope) + filters.whereSql() + ORDER + " LIMIT :limit OFFSET :offset")
                .param("offset", offset).param("limit", limit).params(scope.parameters())
                .query(TaskPackage.class).list();
    }

    int count(RdQueries filters) {
        return filters.bind(jdbc, RdQueries.PROJECT_TREE + "SELECT COUNT(*) " + FROM + filters.whereSql())
                .query(Integer.class).single();
    }

    Optional<TaskPackage> find(long projectId, long id, SqlScope taskScope) {
        return jdbc.sql(scopedSelect(taskScope) + " WHERE pack.project_id=:project AND pack.id=:id")
                .param("project", projectId).param("id", id).params(taskScope.parameters())
                .query(TaskPackage.class).optional();
    }

    List<TaskPackage> gantt(long projectId, Long packageId, SqlScope taskScope) {
        var sql = scopedSelect(taskScope) + " WHERE pack.project_id=:project AND (counts.task_count>0 OR NOT EXISTS ("
                + "SELECT 1 FROM t_rd_task other WHERE other.project_id=pack.project_id AND other.package_id=pack.id))";
        var query = jdbc.sql(sql + (packageId == null ? "" : " AND pack.id=:id") + " ORDER BY pack.id")
                .param("project", projectId).params(taskScope.parameters());
        if (packageId != null) query.param("id", packageId);
        return query.query(TaskPackage.class).list();
    }

    private static String scopedSelect(SqlScope scope) {
        return SELECT + COUNTS.formatted(RdTaskSql.COUNTS, scope.predicate());
    }

    Optional<LockedPackage> lock(long projectId, long id, boolean update) {
        return jdbc.sql("""
                SELECT id,version,due_date FROM t_rd_task_package WHERE project_id=:project AND id=:id
                """ + (update ? " FOR UPDATE" : " FOR SHARE"))
                .param("project", projectId).param("id", id).query(LockedPackage.class).optional();
    }

    List<String> deadlineConflicts(long projectId, long packageId, LocalDate dueOn) {
        return jdbc.sql("""
                SELECT task_no FROM t_rd_task WHERE project_id=:project AND package_id=:package
                  AND status<>'CANCELLED' AND (planned_end_date IS NULL OR planned_end_date>:dueOn)
                ORDER BY id FOR SHARE
                """).param("project", projectId).param("package", packageId).param("dueOn", dueOn)
                .query(String.class).list();
    }

    long insert(long projectId, String number, long issuer, LocalDate issuedOn, PackageWrite input, LocalDateTime now) {
        var key = new GeneratedKeyHolder();
        fields("""
                INSERT INTO t_rd_task_package(project_id,package_no,name,source_description,issued_by,issued_on,
                    due_date,description,create_time,update_time)
                VALUES (:project,:number,:name,:source,:issuer,:issuedOn,:dueOn,:description,:now,:now)
                """, projectId, input, now).param("number", number).param("issuer", issuer).param("issuedOn", issuedOn)
                .update(key, "id");
        return key.getKey().longValue();
    }

    void update(long projectId, long id, PackageWrite input, LocalDateTime now) {
        RdChecks.updated(fields("""
                UPDATE t_rd_task_package SET name=:name,source_description=:source,due_date=:dueOn,
                  description=:description,version=version+1,update_time=:now
                WHERE project_id=:project AND id=:id AND version=:version
                """, projectId, input, now).param("id", id).param("version", input.version()).update());
    }

    void delete(long projectId, long id, long version) {
        RdChecks.updated(jdbc.sql("""
                DELETE FROM t_rd_task_package WHERE project_id=:project AND id=:id AND version=:version
                """).param("project", projectId).param("id", id).param("version", version).update());
    }

    private JdbcClient.StatementSpec fields(String sql, long projectId, PackageWrite input, LocalDateTime now) {
        return jdbc.sql(sql).param("project", projectId).param("name", input.name().strip())
                .param("source", RdChecks.text(input.sourceDescription(), "sourceDescription")).param("dueOn", input.dueDate())
                .param("description", RdChecks.text(input.description(), "description")).param("now", now);
    }

    record LockedPackage(long id, long version, LocalDate dueDate) {
    }
}
