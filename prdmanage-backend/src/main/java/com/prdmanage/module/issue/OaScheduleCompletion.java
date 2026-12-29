package com.prdmanage.module.issue;

import java.time.LocalDateTime;
import org.springframework.jdbc.core.simple.JdbcClient;

/** Shared by the run mappers for both tables. Caller holds the original batch transaction. */
final class OaScheduleCompletion {
    private OaScheduleCompletion() {}

    static void lockRound(JdbcClient db,long round) {
        db.sql("SELECT id FROM t_oa_schedule_round WHERE id=? FOR UPDATE").param(round).query(Long.class).single();
    }

    static void bind(JdbcClient db,long round,String flow,long run,long actor,LocalDateTime started) {
        boolean allowed=db.sql("SELECT id FROM t_user WHERE id=? AND status='ACTIVE' AND is_system_admin=1 FOR SHARE")
                .param(actor).query(Long.class).optional().isPresent();
        if (!allowed) throw new ScheduledFlowAdapter.Revoked();
        lockRound(db,round);
        String key=flow.equals("BSCM04")?"issue_run_id":"support_run_id";
        int count=db.sql("""
            UPDATE t_oa_schedule_item SET %s=?,state='RUNNING',started_at=?,dispatch_snapshot=NULL
            WHERE round_id=? AND workflow_type=? AND state='PENDING'
            """.formatted(key)).params(run,started,round,flow).update();
        if (count!=1) throw new IllegalStateException("计划任务已失效");
    }

    static void finished(JdbcClient db,String table,long id,LocalDateTime now) {
        String key=table.equals("t_oa_sync_run")?"issue_run_id":"support_run_id";
        Long round=db.sql("SELECT round_id FROM t_oa_schedule_item WHERE "+key+"=?")
                .param(id).query(Long.class).optional().orElse(null);
        if (round==null) return;
        lockRound(db,round);
        update(db,round,table,key);
        OaScheduleRoundMapper.summarize(db,round,now);
    }

    static void recover(JdbcClient db,LocalDateTime now) {
        var ids=db.sql("SELECT id FROM t_oa_schedule_round WHERE state='RUNNING' ORDER BY id")
                .query(Long.class).list();
        for (long id:ids) {
            lockRound(db,id);
            db.sql("""
                 UPDATE t_oa_schedule_item SET state='FAILED',reason_code='INTERRUPTED',dispatch_snapshot=NULL,finished_at=?
                 WHERE round_id=? AND state='PENDING'
                 """).params(now,id).update();
            update(db,id,"t_oa_sync_run","issue_run_id");
            update(db,id,"t_presales_oa_sync_run","support_run_id");
            OaScheduleRoundMapper.summarize(db,id,now);
        }
    }

    private static void update(JdbcClient db,long round,String table,String key) {
        String typeGuard=key.equals("issue_run_id")?"i.workflow_type='BSCM04'":"i.workflow_type=r.workflow_type";
        db.sql("""
            UPDATE t_oa_schedule_item i JOIN %s r ON i.%s=r.id AND %s
            SET i.state=r.status,i.started_at=r.started_at,i.finished_at=r.finished_at,
                i.created_count=r.created_count,i.updated_count=r.updated_count,
                i.unchanged_count=r.unchanged_count,i.failed_count=r.failed_count,
                i.reason_code=CASE
                    WHEN r.status='SUCCEEDED' THEN IF(r.raw_row_count=0,'NO_DATA',NULL)
                    WHEN r.status='PARTIAL_FAILED' THEN 'PARTIAL_FAILED'
                    WHEN r.batch_error LIKE '%%拉取超时%%' THEN 'TIMEOUT'
                    WHEN r.batch_error LIKE '%%手动停止%%' THEN 'CANCELLED'
                    WHEN r.batch_error LIKE '%%服务重启%%' THEN 'INTERRUPTED'
                    WHEN r.batch_error LIKE '%%未能调度%%' THEN 'DISPATCH_FAILED'
                    ELSE 'RUN_FAILED' END
            WHERE i.round_id=? AND i.state='RUNNING' AND r.finished_at IS NOT NULL
            """.formatted(table,key,typeGuard)).param(round).update();
    }
}
