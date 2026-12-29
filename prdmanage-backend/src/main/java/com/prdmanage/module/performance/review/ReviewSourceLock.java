package com.prdmanage.module.performance.review;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/** Hold until commit. Source writers and the last verification of a revision share this row. */
public final class ReviewSourceLock {
    private ReviewSourceLock() {}

    public static void lock(JdbcClient db) {
        if (!TransactionSynchronizationManager.isActualTransactionActive())
            throw new IllegalStateException("Review source changes require a transaction");
        db.sql("SELECT id FROM t_review_source_guard WHERE id=1 FOR UPDATE").query(Integer.class).single();
    }
    // Record only real changes against a frozen input. Compare once, after participant replacement.
    public static void rd(JdbcClient db, long id) {
        rd(db,java.util.List.of(id));
    }

    public static void rd(JdbcClient db, java.util.Collection<Long> ids) {
        if (ids.isEmpty()) return;
        for (var callback:TransactionSynchronizationManager.getSynchronizations()) {
            if (callback instanceof Changed changed) {
                changed.ids.addAll(ids);
                return;
            }
        }
        lock(db);
        var changed=new Changed(db);
        changed.ids.addAll(ids);
        TransactionSynchronizationManager.registerSynchronization(changed);
    }

    private static final class Changed implements org.springframework.transaction.support.TransactionSynchronization {
        private final JdbcClient db;
        private final java.util.Set<Long> ids=new java.util.TreeSet<>();
        Changed(JdbcClient db) { this.db=db; }

        @Override public void beforeCommit(boolean readOnly) {
            db.sql("""
                INSERT INTO t_review_rd_difference(month,task_id,observed_at)
                SELECT p.month,CAST(i.source_key AS UNSIGNED),UTC_TIMESTAMP(3)
                FROM t_review_period p JOIN t_review_input i ON i.month=p.month AND i.revision=p.revision
                LEFT JOIN t_rd_task t ON t.id=IF(i.source_type='RD_TASK',CAST(i.source_key AS UNSIGNED),NULL)
                WHERE p.state='FROZEN' AND i.source_type='RD_TASK'
                  AND i.source_key IN (:ids)
                  AND (t.id IS NULL OR t.status='CANCELLED' OR NOT(t.planned_end_date <=> i.planned_on)
                    OR NOT(IF(t.status='COMPLETED' AND t.actual_end_date<=p.cutoff_date,t.actual_end_date,NULL) <=> i.completed_on)
                    OR EXISTS (SELECT 1 FROM t_review_owner o WHERE o.input_id=i.id AND NOT EXISTS (
                        SELECT 1 FROM t_rd_task_participant a WHERE a.task_id=t.id AND a.role='OWNER' AND a.user_id=o.user_id))
                    OR EXISTS (SELECT 1 FROM t_rd_task_participant a WHERE a.task_id=t.id AND a.role='OWNER'
                        AND NOT EXISTS (SELECT 1 FROM t_review_owner o WHERE o.input_id=i.id AND o.user_id=a.user_id)))
                ON DUPLICATE KEY UPDATE task_id=t_review_rd_difference.task_id
                """).param("ids",ids.stream().map(String::valueOf).toList()).update();
        }
    }
}
