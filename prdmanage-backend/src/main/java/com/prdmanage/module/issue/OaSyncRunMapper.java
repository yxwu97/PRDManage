package com.prdmanage.module.issue;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.prdmanage.common.ApiException;
import com.prdmanage.common.BusinessClock;
import java.time.LocalDateTime;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Repository;

@Repository
class OaSyncRunMapper {
    record Snapshot(long runId, String status, String stage, String startDate, Integer rawRowCount, Integer totalCount,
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
            FROM t_oa_sync_run
            """;
    private final JdbcClient jdbc;
    private final BusinessClock clock;
    private final ObjectMapper json;

    OaSyncRunMapper(JdbcClient jdbc, BusinessClock clock, ObjectMapper json) {
        this.jdbc = jdbc;
        this.clock = clock;
        this.json = json;
    }

    Snapshot get(long id) {
        return jdbc.sql(SELECT + " WHERE id=?").param(id).query(Snapshot.class).optional()
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "OA_RUN_NOT_FOUND", "OA 同步批次不存在"));
    }

    Snapshot latest() {
        return jdbc.sql(SELECT + " ORDER BY id DESC LIMIT 1").query(Snapshot.class).optional().orElse(null);
    }

    long create(long actor, OaSyncSettingsService.Settings settings) {
        var key = new GeneratedKeyHolder();
        jdbc.sql("""
                INSERT INTO t_oa_sync_run (started_by, config_snapshot, status, stage, started_at)
                VALUES (?, ?, 'QUEUED', 'QUEUED', ?)
                """).params(actor, json.valueToTree(settings).toString(), clock.utcDateTime()).update(key, "id");
        return key.getKey().longValue();
    }

    void fetching(long id) {
        jdbc.sql("UPDATE t_oa_sync_run SET status='RUNNING',stage='FETCHING' WHERE id=?")
                .param(id).update();
    }

    void applying(long id, int rows, int items) {
        jdbc.sql("UPDATE t_oa_sync_run SET stage='APPLYING', raw_row_count=?,total_count=? WHERE id=?")
                .params(rows, items, id).update();
    }

    void stopping(long id, String reason) {
        jdbc.sql("UPDATE t_oa_sync_run SET batch_error=? WHERE id=? AND finished_at IS NULL").params(reason, id).update();
    }

    void finish(long id, String error) {
        jdbc.sql("""
                UPDATE t_oa_sync_run SET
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
                """).param("error", error).param("now", clock.utcDateTime()).param("id", id).update();
    }

    void recover() {
        jdbc.sql("""
                UPDATE t_oa_sync_run SET status='FAILED',stage='DONE',finished_at=?,
                  batch_error=CONCAT(COALESCE(batch_error,'服务重启，同步中断'),
                    IF(total_count IS NULL,'',CONCAT('，剩余 ',total_count-created_count-updated_count-unchanged_count-failed_count,' 项')))
                WHERE finished_at IS NULL
                """).param(clock.utcDateTime()).update();
    }

    List<Failure> failures(long run, long after) {
        return jdbc.sql("""
                SELECT id,danh,row_numbers,archive_date,stage,error_code,reason FROM t_oa_sync_failure
                WHERE run_id=? AND id>? ORDER BY id LIMIT 128
                """).params(run, after).query(Failure.class).list();
    }
}
