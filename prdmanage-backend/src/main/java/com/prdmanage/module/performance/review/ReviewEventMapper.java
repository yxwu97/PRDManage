package com.prdmanage.module.performance.review;

import java.util.List;
import java.util.Set;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class ReviewEventMapper {
    private final JdbcClient db;

    public ReviewEventMapper(JdbcClient db) { this.db = db; }

    public List<ReviewAdjustmentEvent> events(long sheet,String indicator) {
        return db.sql("""
            SELECT event_key,indicator,kind,quantity,recognized_points,provider,evidence_ref,description,
                   status,version,adjustment_change_id
            FROM t_review_event WHERE sheet_id=? AND indicator=? ORDER BY event_key
            """).params(sheet,indicator).query(ReviewAdjustmentEvent.class).list();
    }

    // New client keys must not alias another indicator or a removed event in any prior revision.
    public boolean exists(long sheet,Set<String> keys) {
        if (keys.isEmpty()) return false;
        return db.sql("""
            SELECT EXISTS(SELECT 1 FROM t_review_sheet target
                JOIN t_review_sheet prev ON prev.month=target.month AND prev.user_id=target.user_id
                    AND prev.revision<=target.revision
                JOIN t_review_event e ON e.sheet_id=prev.id
                WHERE target.id=:sheet AND e.event_key IN (:keys))
            """).param("sheet",sheet).param("keys",keys).query(Boolean.class).single();
    }

    public void add(long sheet,ReviewAdjustmentEvent row) {
        check(db.sql("""
            INSERT INTO t_review_event(sheet_id,event_key,indicator,kind,quantity,recognized_points,
                provider,evidence_ref,description,status) VALUES (?,?,?,?,?,?,?,?,?,?)
            """).params(sheet,row.eventKey(),row.indicator(),row.kind(),row.quantity(),row.recognizedPoints(),
                row.provider(),row.evidenceRef(),row.description(),row.status()).update());
    }

    public void edit(long sheet,ReviewAdjustmentEvent row) {
        check(db.sql("""
            UPDATE t_review_event SET kind=?,quantity=?,recognized_points=?,provider=?,evidence_ref=?,description=?,
                adjustment_change_id=NULL,version=version+1
            WHERE sheet_id=? AND event_key=? AND indicator=? AND status='VERIFIED' AND version=?
            """).params(row.kind(),row.quantity(),row.recognizedPoints(),row.provider(),row.evidenceRef(),
                row.description(),sheet,row.eventKey(),row.indicator(),row.version()).update());
    }

    public void remove(long sheet,ReviewAdjustmentEvent row) {
        check(db.sql("""
            DELETE FROM t_review_event WHERE sheet_id=? AND event_key=? AND indicator=? AND version=?
            """).params(sheet,row.eventKey(),row.indicator(),row.version()).update());
    }

    private static void check(int changed) {
        if (changed!=1) throw ReviewErrors.conflict("事项已变化，请刷新后重新核对");
    }
}
