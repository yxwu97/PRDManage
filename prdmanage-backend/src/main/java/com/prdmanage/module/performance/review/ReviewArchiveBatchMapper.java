package com.prdmanage.module.performance.review;

import java.time.LocalDate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class ReviewArchiveBatchMapper {
    private final JdbcClient db;

    public ReviewArchiveBatchMapper(JdbcClient db) { this.db = db; }

    public boolean hasAdjustments(LocalDate month) {
        return db.sql("SELECT EXISTS(SELECT 1 FROM t_performance_adjustment WHERE assessment_month>=DATE_FORMAT(?,'%Y%m'))")
                .param(month).query(Boolean.class).single();
    }

    public void prepare(String batch,String digest) {
        db.sql("""
                UPDATE t_review_cutover SET state='PREPARING',archive_batch=?,check_summary=JSON_OBJECT('attachments',?),version=version+1
                WHERE id=1
                """).params(batch,digest).update();
        db.sql("DELETE FROM t_review_legacy_result WHERE archive_batch=?").param(batch).update();
        db.sql("DELETE FROM t_review_legacy_fact WHERE archive_batch=?").param(batch).update();
    }

    public LocalDate first(LocalDate m) {
        return db.sql("""
                SELECT LEAST(?,COALESCE(MIN(proposed_on),?),
                    COALESCE((SELECT MIN(DATE(DATE_ADD(create_time,INTERVAL 8 HOUR))) FROM t_rd_task),?),
                    COALESCE((SELECT MIN(STR_TO_DATE(CONCAT(assessment_month,'01'),'%Y%m%d'))
                              FROM t_performance_adjustment),?))
                FROM t_issue
                """).params(m,m,m,m).query(LocalDate.class).single().withDayOfMonth(1);
    }

    public boolean complete(String batch, LocalDate month) {
        return db.sql("""
                SELECT EXISTS(SELECT 1 FROM t_review_legacy_fact
                    WHERE archive_batch=? AND month=? AND dimension='CHECKPOINT' AND source_key='complete')
                """).params(batch,month).query(Boolean.class).single();
    }

    public void checkpoint(String batch, LocalDate month) {
        db.sql("""
                INSERT INTO t_review_legacy_fact
                (archive_batch,month,dimension,user_id,source_key,facts,ownership,scope_basis,
                 adjustments,attachment_refs,display_fields)
                VALUES (?,?,'CHECKPOINT',0,'complete',JSON_OBJECT(),JSON_ARRAY(),JSON_OBJECT(),
                        JSON_ARRAY(),JSON_ARRAY(),JSON_OBJECT())
                """).params(batch,month).update();
    }

    public String attachmentDigest() {
        return db.sql("SELECT check_summary->>'$.attachments' FROM t_review_cutover WHERE id=1")
                .query(String.class).single();
    }

    public void activate(String batch,int count,int actorCount) {
        db.sql("""
                UPDATE t_review_cutover SET state='ACTIVE',
                    check_summary=JSON_SET(check_summary,'$.months',?,'$.actors',?,'$.verifiedAt',UTC_TIMESTAMP(3)),version=version+1
                WHERE id=1 AND state='PREPARING' AND archive_batch=?
                """).params(count,actorCount,batch).update();
    }
}
