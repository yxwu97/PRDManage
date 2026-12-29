package com.prdmanage.module.performance.review;

import com.prdmanage.module.performance.review.ReviewRefreshTypes.Attempt;
import java.time.LocalDateTime;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class ReviewRefreshLogMapper {
    private final JdbcClient db;
    public ReviewRefreshLogMapper(JdbcClient db) { this.db=db; }

    /** Diagnostic projection for the operator. No sheet, user, source or exception details. */
    public record Entry(long attemptSeq,String triggerKind,Long oldRevision,Long newRevision,
                        java.time.LocalDate cutoffDate,String ruleVersion,LocalDateTime startedAt,LocalDateTime finishedAt,
                        String outcome,String reasonCode,long failureCount,LocalDateTime lastFailedAt) {}

    public java.util.List<Entry> recent(java.time.LocalDate month) {
        return db.sql("""
            SELECT attempt_seq,trigger_kind,old_revision,new_revision,cutoff_date,rule_version,started_at,finished_at,
                outcome,reason_code,failure_count,last_failed_at
            FROM t_review_refresh_log WHERE month=? ORDER BY attempt_seq DESC LIMIT 100
            """).param(month).query(Entry.class).list();
    }

    // The caller holds the refresh state lock. A successful no-op breaks the series even without a log row.
    void record(Attempt a,LocalDateTime now,String outcome,String reason,Long revision) {
        boolean failed="FAILED".equals(outcome);
        if (failed && "FAILED".equals(a.prior())) {
            Long id=db.sql("""
                SELECT id FROM t_review_refresh_log WHERE month=? ORDER BY attempt_seq DESC LIMIT 1
                """).param(a.month()).query(Long.class).optional().orElse(null);
            if (id!=null && db.sql("""
                UPDATE t_review_refresh_log SET failure_count=failure_count+1,last_failed_at=?
                WHERE id=? AND outcome='FAILED' AND reason_code <=> ? AND trigger_kind=?
                  AND old_revision <=> ? AND cutoff_date=? AND rule_version=?
                """).params(now,id,reason,a.trigger(),a.revision(),a.cutoff(),a.rule()).update()==1) return;
        }
        db.sql("""
            INSERT INTO t_review_refresh_log(month,attempt_seq,trigger_kind,old_revision,new_revision,
                cutoff_date,rule_version,started_at,finished_at,outcome,reason_code,failure_count,last_failed_at)
            VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?)
            """).params(a.month(),a.seq(),a.trigger(),a.revision(),revision,a.cutoff(),a.rule(),a.start(),now,
                    outcome,reason,failed?1:0,failed?now:null).update();
    }
}
