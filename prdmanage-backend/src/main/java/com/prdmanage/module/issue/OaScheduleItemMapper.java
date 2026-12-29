package com.prdmanage.module.issue;

import static com.prdmanage.module.issue.OaScheduleTypes.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.LocalDateTime;
import java.util.List;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class OaScheduleItemMapper {
    private final JdbcClient db;
    private final ObjectMapper json;
    OaScheduleItemMapper(JdbcClient db,ObjectMapper json) { this.db=db; this.json=json; }

    void insert(long round,String type,ScheduledFlowAdapter.Prepared config,String reason,LocalDateTime now) {
        String state=reason==null?"PENDING":failed(reason)?"FAILED":"SKIPPED";
        db.sql("""
            INSERT INTO t_oa_schedule_item(round_id,workflow_type,config_version,enabled_snapshot,start_date,
                date_kind,dispatch_snapshot,state,reason_code,finished_at) VALUES(?,?,?,?,?,?,?,?,?,?)
            """).params(round,type,config==null?null:config.version(),config==null?null:config.enabled(),
                config==null?null:config.settings().startDate(),type.equals("BSAL05")?"APPLY":"ARCHIVE",
                reason==null?json.valueToTree(config.settings()).toString():null,state,reason,reason==null?null:now)
            .update();
    }

    private boolean failed(String reason) {
        return "AUTH_REVOKED".equals(reason) || "INVALID_CONFIG".equals(reason);
    }

    void stop(long round,String type,String reason,LocalDateTime now) {
        OaScheduleCompletion.lockRound(db,round);
        db.sql("""
            UPDATE t_oa_schedule_item SET state=?,reason_code=?,dispatch_snapshot=NULL,finished_at=?
            WHERE round_id=? AND workflow_type=? AND state='PENDING'
            """).params("BUSY".equals(reason)?"SKIPPED":"FAILED",reason,now,round,type).update();
        OaScheduleRoundMapper.summarize(db,round,now);
    }

    private static final String LAST_SUCCESS = """
                SELECT 'BSCM04' AS workflow_type, MAX(finished_at) AS last_success_at
                FROM t_oa_sync_run WHERE status='SUCCEEDED'
                UNION ALL
                SELECT workflow_type, MAX(finished_at) FROM t_presales_oa_sync_run
                WHERE status='SUCCEEDED' GROUP BY workflow_type
                """;

    List<Success> lastSuccesses() {
        var dates=new java.util.HashMap<String,LocalDateTime>();
        for (var row:db.sql(LAST_SUCCESS).query(Success.class).list())
            dates.put(row.workflowType(),row.lastSuccessAt());
        return FLOWS.stream().map(type->new Success(type,dates.get(type))).toList();
    }

    List<Item> list(long round) {
        return db.sql("""
            SELECT i.workflow_type,i.date_kind,i.start_date,i.config_version,
                COALESCE(i.issue_run_id,i.support_run_id) AS run_id,i.started_at,i.finished_at,
                latest.last_success_at,i.state,i.created_count,i.updated_count,i.unchanged_count,i.failed_count,i.reason_code
            FROM t_oa_schedule_item i LEFT JOIN (
            """ + LAST_SUCCESS + """
            ) latest ON CONVERT(latest.workflow_type USING ascii) COLLATE ascii_bin=i.workflow_type
            WHERE i.round_id=?
            ORDER BY FIELD(i.workflow_type,'COM04','SER01','BSAL05','BSCM04','SER02')
            """).param(round).query(Item.class).list();
    }
}
