package com.prdmanage.module.rd.imp;

import static com.prdmanage.module.rd.imp.RdImportTypes.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Repository;

@Repository
class RdProjectImportMapper {
    private static final String SELECT = """
            SELECT id AS run_id,status,file_name,sheet_count,processed_sheets,current_sheet_name,
                   total_rows,processed_rows,succeeded_count,failed_count,created_project_count,
                   created_package_count,created_task_count,updated_task_count,imported_document_count,
                   batch_error,
                   status NOT IN ('QUEUED','RUNNING') AND failed_count>0 AS failure_exportable,
                   started_at,finished_at
            FROM t_rd_project_import_run
            """;

    private final JdbcClient jdbc;
    private final ObjectMapper json;

    RdProjectImportMapper(JdbcClient jdbc, ObjectMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    long create(long actor, String fileName, int sheets, int rows, LocalDateTime now) {
        var key = new GeneratedKeyHolder();
        jdbc.sql("""
                INSERT INTO t_rd_project_import_run
                    (started_by,file_name,status,sheet_count,total_rows,started_at)
                VALUES (:actor,:name,'QUEUED',:sheets,:rows,:now)
                """).param("actor", actor).param("name", fileName).param("sheets", sheets)
                .param("rows", rows).param("now", now).update(key, "id");
        return key.getKeyAs(Number.class).longValue();
    }

    Optional<RdImportRun> get(long runId) {
        return jdbc.sql(SELECT + " WHERE id=:id").param("id", runId).query(RdImportRun.class).optional();
    }

    Optional<RdImportRun> latest() {
        return jdbc.sql(SELECT + " ORDER BY id DESC LIMIT 1").query(RdImportRun.class).optional();
    }

    void recover(LocalDateTime now) {
        jdbc.sql("""
                UPDATE t_rd_project_import_run
                SET status='FAILED', batch_error='导入因服务重启中断，可重新提交原工作簿',
                    current_sheet_name=NULL, finished_at=:now
                WHERE status IN ('QUEUED','RUNNING')
                """).param("now", now).update();
    }

    void currentSheet(long runId, String name) {
        jdbc.sql("""
                UPDATE t_rd_project_import_run
                SET status='RUNNING', current_sheet_name=:name
                WHERE id=:id
                """).param("id", runId).param("name", name).update();
    }

    void projectCreated(long runId) {
        jdbc.sql("""
                UPDATE t_rd_project_import_run SET created_project_count=created_project_count+1 WHERE id=:id
                """).param("id", runId).update();
    }

    void rowApplied(long runId, Applied applied) {
        jdbc.sql("""
                UPDATE t_rd_project_import_run
                SET processed_rows=processed_rows+1, succeeded_count=succeeded_count+1,
                    created_package_count=created_package_count+:packages,
                    created_task_count=created_task_count+:created, updated_task_count=updated_task_count+:updated,
                    imported_document_count=imported_document_count+:docs
                WHERE id=:id
                """).param("id", runId).param("packages", applied.packages()).param("created", applied.created())
                .param("updated", applied.updated()).param("docs", applied.documents()).update();
    }

    void failure(long runId, String sheet, RowSpec row, String code, String reason, int skippedRows) {
        var kind = row == null ? Kind.SHEET : row.kind();
        String raw = row == null ? null : json.valueToTree(row.raw()).toString();
        jdbc.sql("""
                INSERT INTO t_rd_project_import_failure
                    (run_id,sheet_name,\u0060row_number\u0060,record_kind,work_content,parent_name,error_code,reason,raw_row)
                VALUES (:run,:sheet,:number,:kind,:work,:parent,:code,:reason,:raw)
                """).param("run", runId).param("sheet", sheet).param("number", row == null ? null : row.number())
                .param("kind", kind.name()).param("work", row == null ? null : row.work())
                .param("parent", row == null ? null : row.parent()).param("code", code)
                .param("reason", reason).param("raw", raw).update();
        jdbc.sql("""
                UPDATE t_rd_project_import_run
                SET failed_count=failed_count+1,processed_rows=processed_rows+:rows
                WHERE id=:id
                """).param("id", runId).param("rows", skippedRows).update();
    }

    void sheetFinished(long runId) {
        jdbc.sql("""
                UPDATE t_rd_project_import_run SET processed_sheets=processed_sheets+1 WHERE id=:id
                """).param("id", runId).update();
    }

    void finish(long runId, String batchError, LocalDateTime now) {
        jdbc.sql("""
                UPDATE t_rd_project_import_run
                SET status=CASE
                        WHEN :error IS NOT NULL THEN 'FAILED'
                        WHEN failed_count=0 THEN 'SUCCEEDED'
                        WHEN succeeded_count=0 AND created_project_count=0 THEN 'FAILED'
                        ELSE 'PARTIAL_FAILED' END,
                    batch_error=:error,current_sheet_name=NULL,finished_at=:now
                WHERE id=:id
                """).param("id", runId).param("error", batchError, java.sql.Types.VARCHAR).param("now", now).update();
    }

    List<Failure> failures(long runId, long after, int limit) {
        return jdbc.sql("""
                SELECT id,sheet_name,\u0060row_number\u0060,record_kind,work_content,parent_name,error_code,reason
                FROM t_rd_project_import_failure WHERE run_id=:run AND id>:after ORDER BY id LIMIT :limit
                """).param("run", runId).param("after", after).param("limit", limit).query(Failure.class).list();
    }
}
