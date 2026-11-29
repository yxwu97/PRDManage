package com.prdmanage.module.rd;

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
            SELECT p.*,u.display_name AS issued_by_name,
                (SELECT COUNT(*) FROM t_rd_task t WHERE t.project_id=p.project_id AND t.package_id=p.id) AS task_count,
                (SELECT COUNT(*) FROM t_rd_task t WHERE t.project_id=p.project_id AND t.package_id=p.id AND t.status='NOT_STARTED') AS not_started_count,
                (SELECT COUNT(*) FROM t_rd_task t WHERE t.project_id=p.project_id AND t.package_id=p.id AND t.status='IN_PROGRESS') AS in_progress_count,
                (SELECT COUNT(*) FROM t_rd_task t WHERE t.project_id=p.project_id AND t.package_id=p.id AND t.status='COMPLETED') AS completed_count,
                (SELECT COUNT(*) FROM t_rd_task t WHERE t.project_id=p.project_id AND t.package_id=p.id AND t.status='CANCELLED') AS cancelled_count
            FROM t_rd_task_package p JOIN t_user u ON u.id=p.issued_by WHERE p.project_id=:project
            """;
    private final JdbcClient jdbc;

    RdTaskPackageMapper(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    List<TaskPackage> list(long projectId, long offset, int limit) {
        return jdbc.sql(PROJECTION + " ORDER BY p.update_time DESC,p.id DESC LIMIT :limit OFFSET :offset")
                .param("project", projectId).param("offset", offset).param("limit", limit)
                .query(TaskPackage.class).list();
    }

    int count(long projectId) {
        return jdbc.sql("SELECT COUNT(*) FROM t_rd_task_package WHERE project_id=:project")
                .param("project", projectId).query(Integer.class).single();
    }

    Optional<TaskPackage> find(long projectId, long id) {
        return jdbc.sql(PROJECTION + " AND p.id=:id").param("project", projectId).param("id", id)
                .query(TaskPackage.class).optional();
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

    private JdbcClient.StatementSpec fields(String sql, long projectId, PackageWrite input, LocalDateTime now) {
        return jdbc.sql(sql).param("project", projectId).param("name", input.name().strip())
                .param("source", RdChecks.text(input.sourceDescription(), "sourceDescription")).param("dueOn", input.dueDate())
                .param("description", RdChecks.text(input.description(), "description")).param("now", now);
    }

    record LockedPackage(long id, long version, LocalDate dueDate) {
    }
}
