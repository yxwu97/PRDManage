package com.prdmanage.module.performance.review;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class ReviewOaBackfillMapper {
    private final JdbcClient db;

    public ReviewOaBackfillMapper(JdbcClient db) {
        this.db = db;
    }

    record Batch(long id, String status, LocalDateTime started, LocalDateTime finished,
                 Integer total, Integer rawCount, int failed) {}
    record Row(String key, long source, String raw, String mapping) {}
    record Observation(String key, long source, String node, String quality) {}

    // Retained source tables describe the most recent import, not an arbitrary previous run.
    Optional<Batch> lockLatest(String type) {
        ReviewSourceLock.lock(db);
        boolean issue = "BSCM04".equals(type);
        String from = issue ? "t_oa_sync_run" : "t_presales_oa_sync_run WHERE workflow_type=?";
        var query = db.sql("""
                SELECT id,status,started_at,finished_at,total_count,raw_row_count,failed_count FROM
                """ + from + " ORDER BY id DESC LIMIT 1 FOR UPDATE");
        if (!issue) query.param(type);
        return query.query((rs,i)->new Batch(rs.getLong(1),rs.getString(2),rs.getObject(3,LocalDateTime.class),
                rs.getObject(4,LocalDateTime.class),rs.getObject(5,Integer.class),rs.getObject(6,Integer.class),
                rs.getInt(7))).optional();
    }

    List<Row> snapshot(String type, Batch batch) {
        boolean issue = "BSCM04".equals(type);
        var query = db.sql((issue
                ? "SELECT danh,issue_id,raw_rows,mapping_values FROM t_issue_oa_source WHERE "
                : "SELECT danh,support_id,raw_rows,mapping_values FROM t_presales_oa_source WHERE workflow_type=? AND ")
                + "synced_at BETWEEN ? AND ? ORDER BY 2 FOR SHARE");
        if (!issue) query.param(type);
        return query.params(batch.started(),batch.finished()).query((rs,i)->
                new Row(rs.getString(1),rs.getLong(2),rs.getString(3),rs.getString(4))).list();
    }

    List<Observation> observations(String type, long run) {
        return db.sql("""
                SELECT o.danh,f.source_id,f.node_name,f.quality
                FROM t_review_observation o JOIN t_review_oa_fact f ON o.fact_id=f.id
                WHERE o.workflow_type=? AND o.run_id=? ORDER BY o.danh FOR UPDATE
                """).params(type,run).query((rs,i)->
                new Observation(rs.getString(1),rs.getLong(2),rs.getString(3),rs.getString(4))).list();
    }

    boolean certified(String type, long run) {
        return !db.sql("""
                SELECT 1 FROM t_review_coverage WHERE workflow_type=? AND run_id=? AND state='COMPLETE'
                LIMIT 1 FOR UPDATE
                """).params(type,run).query(Integer.class).list().isEmpty();
    }
}
