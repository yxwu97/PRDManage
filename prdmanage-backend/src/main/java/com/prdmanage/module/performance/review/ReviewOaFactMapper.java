package com.prdmanage.module.performance.review;

import com.fasterxml.jackson.databind.node.ArrayNode;
import com.prdmanage.common.BusinessClock;
import com.prdmanage.common.OaExpectedDate;
import java.time.*;
import java.util.*;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Repository
public class ReviewOaFactMapper {
    private final JdbcClient db;
    private final BusinessClock clock;

    public ReviewOaFactMapper(JdbcClient db, BusinessClock clock) {
        this.db = db;
        this.clock = clock;
    }

    private record Previous(long id, long run, String digest) {}

    @Transactional(propagation=Propagation.MANDATORY)
    public void observe(String type, String key, long sourceId, long run, ArrayNode rows) {
        observe(type,key,sourceId,run,rows,null);
    }

    @Transactional(propagation=Propagation.MANDATORY)
    public void observe(String type, String key, long sourceId, long run, ArrayNode rows,OaExpectedDate expected) {
        var owners = db.sql("BSCM04".equals(type)
                ? "SELECT user_id FROM t_issue_participant WHERE issue_id=? AND role='OWNER' ORDER BY user_id"
                : "SELECT user_id FROM t_presales_support_participant WHERE support_id=? AND role='OWNER' ORDER BY user_id")
                .param(sourceId).query(Long.class).list();
        observeSnapshot(type,key,sourceId,run,rows,owners,expected);
    }

    @Transactional(propagation=Propagation.MANDATORY)
    public void observeSnapshot(String type,String key,long sourceId,long run,ArrayNode rows,List<Long> owners) {
        observeSnapshot(type,key,sourceId,run,rows,owners,null);
    }

    @Transactional(propagation=Propagation.MANDATORY)
    void observeSnapshot(String type,String key,long sourceId,long run,ArrayNode rows,List<Long> owners,
                         OaExpectedDate supplied) {
        var last = db.sql("""
            SELECT f.id,o.run_id,f.digest FROM t_review_observation o JOIN t_review_oa_fact f ON f.id=o.fact_id
            WHERE o.workflow_type=? AND o.danh=? ORDER BY o.run_id DESC LIMIT 1 FOR UPDATE
            """).params(type,key).query((rs,n)->new Previous(rs.getLong(1),rs.getLong(2),rs.getString(3)))
                .optional().orElse(null);
        if (last!=null && last.run()>=run) return;
        OaExpectedDate expected=ReviewOaEvidence.expectedWorkflow(type)
                ? (supplied==null ? OaExpectedDate.resolve(rows,null) : supplied) : null;
        String state=expected==null ? null : expected.state();
        var fact = ReviewOaEvidence.parse(type,rows,expected);
        String title = ReviewOaEvidence.title(type,key,rows);
        String digest = fact.digest(sourceId,owners,title,state);
        long id;
        if (last!=null && last.digest().equals(digest)) id = last.id();
        else {
            var holder = new GeneratedKeyHolder();
            var completed = fact.completedAt()==null ? null : LocalDateTime.ofInstant(fact.completedAt(),ZoneOffset.UTC);
            db.sql("""
                INSERT INTO t_review_oa_fact(workflow_type,danh,source_id,run_id,observed_at,node_name,
                    applied_on,plan_on,completed_at,completion_field,digest,quality,owner_ids,source_title,expected_state)
                VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)
                """).params(type,key,sourceId,run,clock.utcDateTime(),fact.node(),fact.appliedOn(),fact.planOn(),
                        completed,fact.completionField(),digest,fact.quality(),owners.toString(),title,state).update(holder);
            id = Objects.requireNonNull(holder.getKey()).longValue();
        }
        db.sql("INSERT INTO t_review_observation(workflow_type,run_id,danh,fact_id) VALUES(?,?,?,?)")
                .params(type,run,key,id).update();
    }

    static final String LATEST = """
        WITH batches AS (
            SELECT _utf8mb4'BSCM04' COLLATE utf8mb4_bin AS flow,id FROM t_oa_sync_run WHERE status='SUCCEEDED' AND finished_at<?
            UNION ALL
            SELECT CONVERT(workflow_type USING utf8mb4) COLLATE utf8mb4_bin,id
            FROM t_presales_oa_sync_run WHERE status='SUCCEEDED' AND finished_at<?
        ), latest AS (
            SELECT o.workflow_type,o.danh,MAX(o.run_id) AS run_id FROM t_review_observation o
            JOIN batches b ON o.workflow_type=b.flow AND o.run_id=b.id GROUP BY o.workflow_type,o.danh
        )
        SELECT f.*,l.run_id AS latest_run FROM latest l
        JOIN t_review_observation o USING (workflow_type,danh,run_id)
        JOIN t_review_oa_fact f ON f.id=o.fact_id
        """;

    static LocalDateTime limit(LocalDate cutoff) {
        return cutoff.plusDays(1).atStartOfDay(BusinessClock.BUSINESS_ZONE).withZoneSameInstant(ZoneOffset.UTC).toLocalDateTime();
    }

    public List<ReviewTaskSelection.Task> load(LocalDate cutoff) {
        return load(cutoff,false);
    }

    List<ReviewTaskSelection.Task> load(LocalDate cutoff,boolean expectedDates) {
        return load(cutoff,expectedDates,false);
    }

    List<ReviewTaskSelection.Task> load(LocalDate cutoff,boolean expectedDates,boolean includeMissingPlan) {
        var until = limit(cutoff);
        return db.sql(LATEST).params(until,until).query((rs,n)->{
            var owners = new LinkedHashSet<Long>();
            String array = rs.getString("owner_ids");
            for (String token : array.substring(1,array.length()-1).split(",")) {
                if (!token.isBlank()) owners.add(Long.valueOf(token.strip()));
            }
            var completed = rs.getObject("completed_at",LocalDateTime.class);
            String type = rs.getString("workflow_type");
            String quality = ReviewOaEvidence.effectiveQuality(type,rs.getString("node_name"),rs.getString("quality"));
            String title = rs.getString("source_title");
            LocalDate plan=rs.getObject("plan_on",LocalDate.class);
            boolean byExpected=expectedDates && ReviewOaEvidence.expectedWorkflow(type);
            String basis=rs.getString("expected_state");
            if (byExpected && basis==null) plan=null;
            else if (!byExpected && basis!=null && ReviewOaEvidence.expectedWorkflow(type))
                plan=ReviewOaEvidence.legacyPlan(rs.getObject("applied_on",LocalDate.class));
            return ReviewTaskSelection.classify(type,rs.getString("danh"),
                    rs.getLong("id"),rs.getString("latest_run"),title==null ? "来源未提供标题" : title,
                    plan,
                    completed==null ? null : ReviewOaEvidence.day(completed.toInstant(ZoneOffset.UTC)),
                    quality,owners,cutoff,byExpected,"INVALID".equals(basis),includeMissingPlan);
        }).list();
    }
}
