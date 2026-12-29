package com.prdmanage.module.performance.review;

import static com.prdmanage.module.performance.review.ReviewRefreshTypes.*;

import com.prdmanage.common.BusinessClock;
import java.time.LocalDate;
import java.util.List;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class ReviewRefreshMapper {
    private final JdbcClient db;
    private final BusinessClock clock;
    private final ReviewRefreshLogMapper logs;
    public ReviewRefreshMapper(JdbcClient db,BusinessClock clock,ReviewRefreshLogMapper logs) {
        this.db=db;
        this.clock=clock;
        this.logs=logs;
    }

    private static final String READ="""
        SELECT month,attempt_seq,state,started_at,checked_at,published_at,published_revision,
               last_success_at,reason_code,retry_at,role_seq,applied_role_seq FROM t_review_refresh WHERE month=?
        """;

    public State find(LocalDate month) {
        return db.sql(READ).param(month).query(State.class).optional().orElse(null);
    }

    // Registered once per changed assignment batch, in the same transaction as the assignments.
    public void markRoleChange(LocalDate month) {
        db.sql("""
            INSERT INTO t_review_refresh(month,role_seq,attempt_seq,state)
            VALUES (?,1,1,'WAITING')
            ON DUPLICATE KEY UPDATE role_seq=role_seq+1,attempt_seq=attempt_seq+1,
                state='WAITING',reason_code=NULL,retry_at=NULL
            """).param(month).update();
    }

    public boolean rolePending(LocalDate month) {
        return db.sql("SELECT role_seq<>applied_role_seq FROM t_review_refresh WHERE month=?")
                .param(month).query(Boolean.class).optional().orElse(false);
    }

    boolean running(Attempt a) {
        return db.sql("""
            SELECT EXISTS(SELECT 1 FROM t_review_refresh
                WHERE month=? AND attempt_seq=? AND role_seq=? AND state='RUNNING')
            """).params(a.month(),a.seq(),a.roleSeq()).query(Boolean.class).single();
    }

    record Interrupted(LocalDate month,long attemptSeq,long roleSeq,java.time.LocalDateTime startedAt,
                       LocalDate attemptCutoff,String attemptRule,Long attemptOldRevision,Long publishedRevision) {}

    List<Interrupted> interrupted() {
        return db.sql("""
                SELECT month,attempt_seq,role_seq,started_at,attempt_cutoff,attempt_rule,attempt_old_revision,published_revision
                FROM t_review_refresh WHERE state='RUNNING'
                """).query(Interrupted.class).list();
    }

    Attempt claim(LocalDate month,Long old,LocalDate cutoff,String rule,String trigger) {
        db.sql("INSERT INTO t_review_refresh(month) VALUES(?) ON DUPLICATE KEY UPDATE month=month")
                .param(month).update();
        var row=db.sql(READ+" FOR UPDATE").param(month).query(State.class).single();
        var now=clock.utcDateTime();
        if ("AUTO".equals(trigger) && row.retryAt()!=null && row.retryAt().isAfter(now)) return null;
        db.sql("""
            UPDATE t_review_refresh SET attempt_seq=attempt_seq+1,state='RUNNING',started_at=?,retry_at=NULL,reason_code=NULL,
                attempt_cutoff=?,attempt_rule=?,attempt_old_revision=?
            WHERE month=?
            """).params(now,cutoff,rule,old,month).update();
        return new Attempt(month,row.attemptSeq()+1,now,row.state(),trigger,old,cutoff,rule,row.roleSeq());
    }

    void manual(ReviewPeriodMapper.Period period,String rule,LocalDate cutoff,String trigger) {
        if (!period.month().equals(clock.businessDate().withDayOfMonth(1)) && !rolePending(period.month())) return;
        var a=claim(period.month(),period.revision()==0?null:period.revision(),cutoff,rule,trigger);
        published(a,period.revision()+1);
    }

    void published(Attempt a,long revision) {
        var now=clock.utcDateTime();
        int n=db.sql("""
            UPDATE t_review_refresh SET state='CURRENT',checked_at=?,published_at=?,published_revision=?,last_success_at=?,
                applied_role_seq=role_seq
            WHERE month=? AND attempt_seq=? AND role_seq=? AND state='RUNNING'
            """).params(now,now,revision,now,a.month(),a.seq(),a.roleSeq()).update();
        if (n!=1) throw ReviewErrors.conflict("本次刷新已过期");
        logs.record(a,now,"PUBLISHED",null,revision);
    }

    boolean unchanged(Attempt a) {
        var now=clock.utcDateTime();
        return db.sql("""
            UPDATE t_review_refresh SET state='CURRENT',checked_at=?,last_success_at=?,published_revision=?,
                applied_role_seq=role_seq
            WHERE month=? AND attempt_seq=? AND role_seq=? AND state='RUNNING'
            """).params(now,now,a.revision(),a.month(),a.seq(),a.roleSeq()).update()==1;
    }

    void finish(Attempt a,String state,String reason,int retrySeconds,boolean log) {
        var now=clock.utcDateTime();
        int n=db.sql("""
            UPDATE t_review_refresh SET state=?,reason_code=?,checked_at=?,retry_at=?
            WHERE month=? AND attempt_seq=? AND role_seq=? AND state='RUNNING'
            """).params(state,reason,now,retrySeconds<=0?null:now.plusSeconds(retrySeconds),a.month(),a.seq(),a.roleSeq()).update();
        if (n==1 && log) logs.record(a,now,state,reason,null);
    }

    void invalidate(LocalDate month) {
        db.sql("""
            UPDATE t_review_refresh SET attempt_seq=attempt_seq+1,state='WAITING',reason_code=NULL,retry_at=NULL
            WHERE month=? AND state='RUNNING'
            """).param(month).update();
    }
}
