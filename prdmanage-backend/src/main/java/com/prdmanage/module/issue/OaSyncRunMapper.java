package com.prdmanage.module.issue;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.prdmanage.common.ApiException;
import com.prdmanage.common.BusinessClock;
import java.time.LocalDateTime;
import java.util.List;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Repository;

@Repository
public class OaSyncRunMapper {
    public record Snapshot(long runId, String status, String stage, String startDate, Integer rawRowCount, Integer totalCount,
                    int processedCount, int createdCount, int updatedCount, int unchangedCount, int failedCount,
                    int pendingCount, String batchError, boolean failureExportable, boolean stopping,
                    LocalDateTime startedAt, LocalDateTime finishedAt) {}
    record Failure(long id, String danh, String rowNumbers, String archiveDate, String stage, String errorCode,
                   String reason) {}
    private static final String SELECT = """
            SELECT id AS run_id, status, stage, config_snapshot->>'$.startDate' AS start_date,
              raw_row_count, total_count, created_count+updated_count+unchanged_count+failed_count AS processed_count,
              created_count, updated_count, unchanged_count, failed_count, pending_count, batch_error,
              finished_at IS NOT NULL AND (failed_count>0 OR batch_error IS NOT NULL) AS failure_exportable,
              finished_at IS NULL AND batch_error IS NOT NULL AS stopping, started_at, finished_at
            FROM %s
            """;
    private final JdbcClient jdbc;
    private final BusinessClock clock;
    private final ObjectMapper json;
    private final String runTable;
    private final String failureTable;

    @Autowired
    OaSyncRunMapper(JdbcClient jdbc, BusinessClock clock, ObjectMapper json) {
        this(jdbc, clock, json, "t_oa_sync_run", "t_oa_sync_failure");
    }

    private OaSyncRunMapper(JdbcClient jdbc, BusinessClock clock, ObjectMapper json, String runTable, String failureTable) {
        this.jdbc = jdbc;
        this.clock = clock;
        this.json = json;
        this.runTable = runTable;
        this.failureTable = failureTable;
    }

    public static OaSyncRunMapper forPresales(JdbcClient jdbc, BusinessClock clock, ObjectMapper json) {
        return new OaSyncRunMapper(jdbc, clock, json, "t_presales_oa_sync_run", "t_presales_oa_sync_failure");
    }

    public Snapshot get(long id) {
        return jdbc.sql(SELECT.formatted(runTable) + " WHERE id=?").param(id).query(Snapshot.class).optional()
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "OA_RUN_NOT_FOUND", "OA 同步批次不存在"));
    }

    public Snapshot latest() {
        return jdbc.sql(SELECT.formatted(runTable) + " ORDER BY id DESC LIMIT 1").query(Snapshot.class).optional().orElse(null);
    }

    public long create(long actor, OaWorkflowClient.Settings settings) {
        var key = new GeneratedKeyHolder();
        jdbc.sql("""
                INSERT INTO %s (started_by, config_snapshot, status, stage, started_at)
                VALUES (?, ?, 'QUEUED', 'QUEUED', ?)
                """.formatted(runTable)).params(actor, json.valueToTree(settings).toString(), clock.utcDateTime()).update(key, "id");
        return key.getKey().longValue();
    }

    public void fetching(long id) {
        jdbc.sql("UPDATE %s SET status='RUNNING',stage='FETCHING' WHERE id=?".formatted(runTable))
                .param(id).update();
    }

    public void applying(long id, int rows, int items) {
        jdbc.sql("UPDATE %s SET stage='APPLYING', raw_row_count=?,total_count=? WHERE id=?".formatted(runTable))
                .params(rows, items, id).update();
    }

    void replaying(long id, int extraItems) {
        int updated = jdbc.sql("""
                UPDATE %s SET stage='REPLAYING',total_count=total_count+?
                WHERE id=? AND finished_at IS NULL
                """.formatted(runTable)).params(extraItems, id).update();
        if (updated != 1) throw new IllegalStateException("批次已结束或不存在");
    }

    public void stopping(long id, String reason) {
        jdbc.sql("UPDATE %s SET batch_error=? WHERE id=? AND finished_at IS NULL".formatted(runTable)).params(reason, id).update();
    }

    public void finish(long id, String error) {
        jdbc.sql("""
                UPDATE %s SET
                  status=CASE WHEN batch_error IS NOT NULL OR :error IS NOT NULL OR total_count IS NULL
                                OR total_count<>created_count+updated_count+unchanged_count+failed_count THEN 'FAILED'
                              WHEN failed_count=0 THEN 'SUCCEEDED'
                              WHEN failed_count=total_count THEN 'FAILED'
                              ELSE 'PARTIAL_FAILED' END,
                  batch_error=NULLIF(CONCAT_WS('，',COALESCE(batch_error,:error),
                    CASE WHEN total_count IS NULL AND batch_error IS NULL AND :error IS NULL THEN '未取得处理项总数'
                         WHEN total_count<>created_count+updated_count+unchanged_count+failed_count
                           THEN CONCAT('应处理 ',total_count,' 项，已提交 ',
                                       created_count+updated_count+unchanged_count+failed_count,' 项，剩余 ',
                                       GREATEST(0,total_count-created_count-updated_count-unchanged_count-failed_count),' 项')
                    END),''),
                  stage='DONE', finished_at=:now
                WHERE id=:id AND finished_at IS NULL
                """.formatted(runTable)).param("error", error).param("now", clock.utcDateTime()).param("id", id).update();
    }

    public void recover() {
        jdbc.sql("""
                UPDATE %s SET status='FAILED',stage='DONE',finished_at=?,
                  batch_error=CONCAT(COALESCE(batch_error,'服务重启，同步中断'),
                    IF(total_count IS NULL,'',CONCAT('，剩余 ',total_count-created_count-updated_count-unchanged_count-failed_count,' 项')))
                WHERE finished_at IS NULL
                """.formatted(runTable)).param(clock.utcDateTime()).update();
    }

    public enum Result {
        CREATED("created_count"), UPDATED("updated_count"), UNCHANGED("unchanged_count"), FAILED("failed_count");

        private final String column;

        Result(String column) { this.column = column; }
    }

    public void count(long runId, Result result, boolean pending) {
        String count = "UPDATE " + runTable + " SET " + result.column + "=" + result.column
                + "+1,pending_count=pending_count+? WHERE id=? AND finished_at IS NULL";
        if (jdbc.sql(count).params(pending ? 1 : 0, runId).update() != 1) {
            throw new IllegalStateException("批次已结束或不存在");
        }
    }

    public void fail(long runId, String danh, List<Integer> numbers, String archiveDate,
                     String stage, String code, String reason, String rawRows) {
        jdbc.sql("""
                INSERT INTO %s (run_id,danh,row_numbers,archive_date,stage,error_code,reason,raw_rows)
                VALUES (?,?,?,?,?,?,?,?)
                """.formatted(failureTable)).params(runId, danh, json.valueToTree(numbers).toString(),
                        archiveDate, stage, code, reason, rawRows).update();
        count(runId, Result.FAILED, false);
    }

    List<Failure> failures(long run, long after) {
        return jdbc.sql("""
                SELECT id,danh,row_numbers,archive_date,stage,error_code,reason FROM %s
                WHERE run_id=? AND id>? ORDER BY id LIMIT 128
                """.formatted(failureTable)).params(run, after).query(Failure.class).list();
    }
}
