package com.prdmanage.module.performance.review;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class ReviewCoverageMapper {
    private final JdbcClient db;

    private final JdbcTemplate batch;

    public ReviewCoverageMapper(JdbcClient db,JdbcTemplate batch) {
        this.db=db;
        this.batch=batch;
    }

    public void lockSource() {
        ReviewSourceLock.lock(db);
    }

    public record Coverage(String type,String state,long run) {}

    public List<Coverage> history(LocalDate cutoff) {
        return db.sql("""
            SELECT workflow_type,state,run_id FROM t_review_coverage WHERE cutoff_date=? ORDER BY run_id
            """).param(cutoff).query((rs,n)->new Coverage(rs.getString(1),rs.getString(2),rs.getLong(3))).list();
    }

    public record Run(long id, boolean successful) {}

    public Map<String,Run> latestRuns(LocalDate cutoff) {
        var upper = ReviewOaFactMapper.limit(cutoff);
        var result = new HashMap<String,Run>();
        db.sql("""
            SELECT _ascii'BSCM04' COLLATE ascii_bin AS flow,id,status='SUCCEEDED' AND finished_at<? AS ok
            FROM t_oa_sync_run WHERE id=(SELECT MAX(id) FROM t_oa_sync_run WHERE started_at<?)
            UNION ALL
            SELECT workflow_type,id,status='SUCCEEDED' AND finished_at<? AS ok
            FROM t_presales_oa_sync_run WHERE id IN (
                SELECT MAX(id) FROM t_presales_oa_sync_run WHERE started_at<? GROUP BY workflow_type)
            """).params(upper,upper,upper,upper).query((rs,n)->{
                result.put(rs.getString(1),new Run(rs.getLong(2),rs.getBoolean(3)));
                return true;
            }).list();
        return result;
    }

    public boolean success(String type,long run) {
        String query = "BSCM04".equals(type)
            ? "SELECT status FROM t_oa_sync_run WHERE id=?"
            : "SELECT status FROM t_presales_oa_sync_run WHERE id=? AND workflow_type=?";
        var statement = db.sql(query).param(run);
        if (!"BSCM04".equals(type)) statement.param(type);
        return "SUCCEEDED".equals(statement.query(String.class).optional().orElse(null));
    }

    public void observe(String type,long run,LocalDate cutoff,String state,LocalDateTime checkedAt) {
        db.sql("""
            INSERT INTO t_review_coverage(workflow_type,run_id,cutoff_date,state,checked_at) VALUES(?,?,?,?,?)
            ON DUPLICATE KEY UPDATE checked_at=checked_at
            """).params(type,run,cutoff,state,checkedAt).update();
    }

    public void recordDifferences(String type,long run,LocalDateTime observedAt) {
        // A new open order needs dated evidence that it existed by the frozen cutoff.
        // These entries flag differences for review, never recreate past node states.
        List<Object[]> differences=new ArrayList<>();
        db.sql("""
                SELECT p.month,f.id,i.id IS NULL AND f.completed_at IS NULL AS needs_working,
                       f.node_name,f.quality
                FROM t_review_period p
                JOIN t_review_observation o ON o.workflow_type=? AND o.run_id=?
                JOIN t_review_oa_fact f ON f.id=o.fact_id
                LEFT JOIN t_review_input i ON i.month=p.month AND i.revision=p.revision
                    AND i.source_type=o.workflow_type AND i.source_key COLLATE utf8mb4_bin=o.danh
                WHERE p.state='FROZEN' AND (i.fact_id<>o.fact_id OR
                    (i.id IS NULL AND p.month<=DATE(f.completed_at + INTERVAL 8 HOUR)
                        AND p.cutoff_date>=COALESCE(f.applied_on,DATE(f.completed_at + INTERVAL 8 HOUR))) OR
                    (i.id IS NULL AND f.completed_at IS NULL AND f.applied_on<=p.cutoff_date))
                ORDER BY p.month,f.id
                """).params(type,run).query(rs->{
                    while (rs.next()) {
                        if (rs.getBoolean("needs_working") && !"WORKING".equals(ReviewOaEvidence.effectiveQuality(
                                type,rs.getString("node_name"),rs.getString("quality")))) continue;
                        differences.add(new Object[]{rs.getObject("month",LocalDate.class),rs.getLong("id"),observedAt});
                    }
                    return differences.size();
                });
        if (!differences.isEmpty()) batch.batchUpdate("""
                INSERT INTO t_review_difference(month,fact_id,observed_at) VALUES(?,?,?)
                ON DUPLICATE KEY UPDATE fact_id=t_review_difference.fact_id
                """,differences);
    }

    public Optional<Long> lockLatest(String type, LocalDate cutoff) {
        return db.sql("""
            SELECT run_id FROM t_review_coverage WHERE workflow_type=? AND cutoff_date=?
            ORDER BY run_id DESC LIMIT 1 FOR UPDATE
            """).params(type,cutoff).query(Long.class).optional();
    }

    public Map<String,String> observed(String type,LocalDate cutoff) {
        Map<String,String> actual = new TreeMap<>();
        var limit = ReviewOaFactMapper.limit(cutoff);
        db.sql(ReviewOaFactMapper.LATEST+" WHERE f.workflow_type=?")
                .params(limit,limit,type).query((rs,n)->{
                    String quality = ReviewOaEvidence.effectiveQuality(type,rs.getString("node_name"),rs.getString("quality"));
                    if ("UNASSIGNED".equals(quality)) return false;
                    if ("DONE".equals(quality)) {
                        var completed = rs.getObject("completed_at",java.time.LocalDateTime.class);
                        if (completed!=null && ReviewOaEvidence.day(completed.toInstant(java.time.ZoneOffset.UTC))
                                .isBefore(cutoff.withDayOfMonth(1))) return false;
                    }
                    actual.put(rs.getString("danh"),quality);
                    return true;
                }).list();
        return actual;
    }

    public void attest(String type,long run,LocalDate cutoff,String state,String baselineRef,String detail,
                       LocalDateTime checkedAt) {
        db.sql("""
            UPDATE t_review_coverage SET state=?,baseline_ref=?,difference_ref=?,checked_at=?
            WHERE workflow_type=? AND run_id=? AND cutoff_date=?
            """).params(state,baselineRef,detail,checkedAt,type,run,cutoff).update();
    }
}
