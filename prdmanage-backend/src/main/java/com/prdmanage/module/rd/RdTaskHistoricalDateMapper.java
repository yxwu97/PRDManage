package com.prdmanage.module.rd;

import com.prdmanage.module.performance.review.ReviewSourceLock;

import com.prdmanage.module.rd.RdTypes.TaskHistoricalDateCandidate;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class RdTaskHistoricalDateMapper {
    private static final String ELIGIBLE = """
            t.status='COMPLETED' AND t.actual_end_date IS NULL AND t.planned_end_date IS NOT NULL
            """;
    private static final String SNAPSHOT = "SELECT t.id,t.project_id,t.task_no,t.version FROM t_rd_task t WHERE ";
    private final JdbcClient jdbc;

    RdTaskHistoricalDateMapper(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    List<TaskHistoricalDateCandidate> candidates(long offset, int limit) {
        return jdbc.sql("""
                SELECT t.id,t.task_no,t.name,t.project_id,p.project_no,p.name AS project_name,
                       t.planned_end_date,t.actual_end_date,t.planned_end_date AS target_actual_end_date,t.version
                FROM t_rd_task t JOIN t_rd_project p ON p.id=t.project_id
                WHERE
                """ + ELIGIBLE + " ORDER BY t.id LIMIT :limit OFFSET :offset")
                .param("limit", limit).param("offset", offset).query(TaskHistoricalDateCandidate.class).list();
    }

    int count() {
        return jdbc.sql("SELECT COUNT(*) FROM t_rd_task t WHERE " + ELIGIBLE).query(Integer.class).single();
    }

    List<Snapshot> matching() {
        return jdbc.sql(SNAPSHOT + ELIGIBLE + " ORDER BY t.id").query(Snapshot.class).list();
    }

    List<Snapshot> selected(Collection<Long> ids) {
        return jdbc.sql(SNAPSHOT + "t.id IN (:ids) ORDER BY t.id").param("ids", ids).query(Snapshot.class).list();
    }

    Optional<LockedDate> lock(long id) {
        return jdbc.sql("SELECT t.id,t.project_id,t.version,t.planned_end_date,t.description,(" + ELIGIBLE
                        + ") AS eligible FROM t_rd_task t WHERE t.id=:id FOR UPDATE")
                .param("id", id).query(LockedDate.class).optional();
    }

    int fillActualEnd(LockedDate task, String description, LocalDateTime now) {
        ReviewSourceLock.rd(jdbc, task.id());
        return jdbc.sql("""
                UPDATE t_rd_task t SET actual_end_date=t.planned_end_date, description=:description,
                    version=t.version+1, update_time=:now
                WHERE t.id=:id AND t.version=:version AND
                """ + ELIGIBLE).param("description", description).param("now", now)
                .param("id", task.id()).param("version", task.version()).update();
    }

    record Snapshot(long id, long projectId, String taskNo, long version) {
    }

    record LockedDate(long id, long projectId, long version, LocalDate plannedEndDate,
                      String description, boolean eligible) {
    }
}
