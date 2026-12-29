package com.prdmanage.module.performance.review;

import java.time.LocalDate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class ReviewPublicationMapper {
    private final JdbcClient db;
    public ReviewPublicationMapper(JdbcClient db) { this.db=db; }

    public void lockSources() { ReviewSourceLock.lock(db); }

    public String lockVersion(long prior) {
        return db.sql("SELECT version FROM t_review_sheet WHERE id=? FOR UPDATE")
                .param(prior).query(String.class).single();
    }

    public int publish(long revision,String ruleVersion,String marks,LocalDate cutoff,String state,long actorId,LocalDate month,long version) {
        return publishRevision(revision,ruleVersion,marks,cutoff,state,actorId,month,version);
    }

    public int publishRevision(long revision,String ruleVersion,String marks,LocalDate cutoff,String state,Long actorId,LocalDate month,long version) {
        return db.sql("""
            UPDATE t_review_period SET revision=?,rule_version=?,version=version+1,source_watermarks=?,cutoff_date=?,state=?,update_by=?
            WHERE month=? AND version=?
            """).params(revision,ruleVersion,marks,cutoff,state,actorId,month,version).update();
    }

    public int differences(LocalDate m) {
        return db.sql("SELECT COUNT(*) FROM t_review_difference WHERE month=?").param(m).query(Integer.class).single();
    }

    public int members(LocalDate m) {
        return db.sql("SELECT COUNT(*) FROM t_review_member WHERE month=? AND in_roster=TRUE")
                .param(m).query(Integer.class).single();
    }

    public int freezeSheets(LocalDate m, long revision) {
        return db.sql("""
                UPDATE t_review_sheet SET state='FROZEN',version=version+1
                WHERE month=? AND revision=? AND state='READY' AND total IS NOT NULL
                """).params(m,revision).update();
    }

    public void freezePeriod(LocalDate m,long actorId) {
        db.sql("UPDATE t_review_period SET state='FROZEN',version=version+1,update_by=? WHERE month=?")
                .params(actorId,m).update();
    }

    public java.util.List<java.util.Map<String,Object>> batches(LocalDate cutoff) {
        return db.sql("""
            SELECT workflow_type,run_id,state,checked_at FROM t_review_coverage
            WHERE cutoff_date=? ORDER BY workflow_type,run_id
            """).param(cutoff).query().listOfRows();
    }

    public void initialize(LocalDate month,LocalDate cutoff,String rule) {
        db.sql("INSERT INTO t_review_period(month,cutoff_date,rule_version) VALUES (?,?,?) ON DUPLICATE KEY UPDATE id=id")
            .params(month,cutoff,rule).update();
    }

}
