package com.prdmanage.module.integration;

import static com.prdmanage.module.integration.IntegrationTypes.*;

import com.prdmanage.common.CurrentUser;
import com.prdmanage.module.access.ObjectAccessService;
import com.prdmanage.module.access.TargetType;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Repository;

@Repository
class IntegrationTaskMapper {
    private static final String FROM = """
            FROM t_integration_task t JOIN t_integration_project p ON p.id=t.project_id
            LEFT JOIN t_user owner ON owner.id=t.owner_id
            """;
    private static final String SELECT = """
            SELECT t.*,CASE WHEN (%1$s) THEN p.name ELSE '' END AS project_name,
                   CASE WHEN (%1$s) THEN p.project_no ELSE '' END AS project_no,owner.display_name AS owner_name,
                   p.archived_at IS NOT NULL AS archived,
                   COALESCE(t.status<>'CANCELLED' AND COALESCE(t.actual_end_date,:today)>t.planned_end_date,FALSE) AS overdue
            """;
    private final JdbcClient jdbc;

    IntegrationTaskMapper(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    IntegrationQuery selection(CurrentUser actor, ObjectAccessService access, TaskFilter filter, boolean activeOnly) {
        var query = new IntegrationQuery();
        query.scope(access.scope(actor, TargetType.INTEGRATION_TASK, "t"), "task_");
        if (activeOnly) query.where("p.archived_at IS NULL");
        if (filter.projectId() != null) query.where("t.project_id=:project", "project", filter.projectId());
        if (filter.ownerId() != null) query.where("t.owner_id=:owner", "owner", filter.ownerId());
        if (filter.status() != null) query.where("t.status=:status", "status", filter.status().name());
        if (filter.plannedEndBefore() != null) {
            query.where("t.planned_end_date<:plannedEndBefore", "plannedEndBefore", filter.plannedEndBefore());
        }
        if (IntegrationChecks.optional(filter.q()) != null) {
            query.where("(t.name LIKE :q ESCAPE '!' OR t.task_no LIKE :q ESCAPE '!')", "q", IntegrationQuery.like(filter.q()));
        }
        return query;
    }

    List<Task> list(IntegrationQuery query, ObjectAccessService access, CurrentUser actor, String sort,
                    long offset, int limit, LocalDate date) {
        String order = IntegrationQuery.sort(sort, Map.of("name","t.name","taskNo","t.task_no",
                "plannedEndDate","t.planned_end_date","updateTime","t.update_time","status","t.status"), "t");
        var project = access.scope(actor, TargetType.INTEGRATION_PROJECT, "p");
        return query.bind(jdbc, SELECT.formatted(project.predicate()) + FROM + query.where()
                        + " ORDER BY " + order + " LIMIT :limit OFFSET :offset")
                .params(project.parameters())
                .param("today", date).param("limit", limit).param("offset", offset).query(Task.class).list();
    }

    int count(IntegrationQuery query) {
        return query.bind(jdbc, "SELECT COUNT(*) " + FROM + query.where()).query(Integer.class).single();
    }

    Optional<Task> find(long id, LocalDate date, ObjectAccessService access, CurrentUser actor) {
        var project = access.scope(actor, TargetType.INTEGRATION_PROJECT, "p");
        return jdbc.sql(SELECT.formatted(project.predicate()) + FROM + " WHERE t.id=:id").params(project.parameters())
                .param("id", id).param("today", date).query(Task.class).optional();
    }

    Optional<TaskState> state(long id, String lock) {
        return jdbc.sql("""
                SELECT id,project_id,task_no,name,owner_id,status,actual_start_date,actual_end_date,version
                FROM t_integration_task WHERE id=:id
                """ + lock).param("id", id).query(TaskState.class).optional();
    }

    Optional<TaskState> lock(long project, long id) {
        return jdbc.sql("""
                SELECT id,project_id,task_no,name,owner_id,status,actual_start_date,actual_end_date,version
                FROM t_integration_task WHERE project_id=:project AND id=:id FOR UPDATE
                """).param("project", project).param("id", id).query(TaskState.class).optional();
    }

    List<Attachment> attachments(long id) {
        return jdbc.sql("""
                SELECT a.file_id,f.original_name,f.media_type,f.size_bytes
                FROM t_integration_task_attachment a JOIN t_file f ON f.id=a.file_id
                WHERE a.task_id=:id ORDER BY a.file_id
                """).param("id", id).query(Attachment.class).list();
    }

    long create(long project, String number, TaskWrite data, LocalDateTime now) {
        var key = new GeneratedKeyHolder();
        fields("""
                INSERT INTO t_integration_task(project_id,task_no,name,owner_id,status,planned_start_date,
                    planned_end_date,description,create_time,update_time)
                VALUES(:project,:number,:name,:owner,'NOT_STARTED',:start,:end,:description,:now,:now)
                """, data, now).param("project", project).param("number", number).update(key, "id");
        return key.getKey().longValue();
    }

    void update(TaskState task, TaskWrite data, LocalDateTime now) {
        IntegrationChecks.updated(fields("""
                UPDATE t_integration_task SET name=:name,owner_id=:owner,planned_start_date=:start,
                    planned_end_date=:end,description=:description,update_time=:now,version=version+1
                WHERE project_id=:project AND id=:id AND version=:version
                """, data, now).param("project", task.projectId()).param("id", task.id())
                .param("version", task.version()).update());
    }

    private JdbcClient.StatementSpec fields(String sql, TaskWrite data, LocalDateTime now) {
        return jdbc.sql(sql).param("name", data.name().strip()).param("owner", data.ownerId())
                .param("start", data.plannedStartDate()).param("end", data.plannedEndDate())
                .param("description", IntegrationChecks.optional(data.description())).param("now", now);
    }

    void transition(TaskState task, TaskStatus status, LocalDate start, LocalDate end, String deliverable, LocalDateTime now) {
        IntegrationChecks.updated(jdbc.sql("""
                UPDATE t_integration_task SET status=:status,actual_start_date=:start,actual_end_date=:end,
                    deliverable=CASE WHEN :status='COMPLETED' THEN :deliverable ELSE deliverable END,
                    update_time=:now,version=version+1 WHERE project_id=:project AND id=:id AND version=:version
                """).param("status", status.name()).param("start", start).param("end", end).param("deliverable", deliverable)
                .param("now", now).param("project", task.projectId()).param("id", task.id())
                .param("version", task.version()).update());
    }

    record TaskState(long id, long projectId, String taskNo, String name, Long ownerId,
                     TaskStatus status, LocalDate actualStartDate, LocalDate actualEndDate, long version) {}
}
