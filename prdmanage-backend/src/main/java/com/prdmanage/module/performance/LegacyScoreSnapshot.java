package com.prdmanage.module.performance;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.prdmanage.common.CurrentUser;
import com.prdmanage.module.access.ObjectScopePolicy;
import com.prdmanage.module.access.TargetType;
import com.prdmanage.module.performance.PerformanceEvaluationRules.AssessmentPeriod;
import com.prdmanage.module.system.permission.PermissionService;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

@Component
public class LegacyScoreSnapshot {
    private final PerformanceMapper issues;
    private final PerformanceTaskMapper tasks;
    private final ObjectScopePolicy access;
    private final PermissionService permissions;
    private final JdbcClient db;
    private final ObjectMapper json;

    public LegacyScoreSnapshot(PerformanceMapper issues, PerformanceTaskMapper tasks, ObjectScopePolicy access,
                               PermissionService permissions, JdbcClient db, ObjectMapper json) {
        this.issues=issues;
        this.tasks=tasks;
        this.access=access;
        this.permissions=permissions;
        this.db=db;
        this.json=json;
    }

    public void capture(String batch, LocalDate month, List<CurrentUser> actors, boolean verify) {
        var period = AssessmentPeriod.forMonth(java.time.YearMonth.from(month),month.plusMonths(1).minusDays(1));
        int count = 0;
        for (var actor : actors) {
            if (!permissions.hasAction(actor,"PERFORMANCE","VIEW")) continue;
            var filter = PerformanceEvaluationRules.assessmentPeople(permissions,actor,null,true,true,null);
            var selection = PerformanceMapper.pageOfPeople(filter,0,Integer.MAX_VALUE);
            var issueScope = access.scope(actor,TargetType.ISSUE,"i");
            var taskScope = access.scope(actor,TargetType.RD_TASK,"t");
            for (var row : issues.totals(selection,period,issueScope)) {
                var score = PerformanceScorer.calculate(row.totals()).score();
                store(batch,month,actor.id(),"ISSUE",row.userId(),score,row.adjustmentScore(),row,
                        issues.penalties(row.userId(),period,issueScope),verify);
                count++;
            }
            for (var row : tasks.totals(selection,period,taskScope)) {
                var score = PerformanceScorer.taskScore(row.overdueDays());
                store(batch,month,actor.id(),"TASK",row.userId(),score,row.adjustmentScore(),row,
                        tasks.penalties(row.userId(),period,taskScope),verify);
                count++;
            }
        }
        if (verify && count != db.sql("SELECT COUNT(*) FROM t_review_legacy_result WHERE archive_batch=? AND month=?")
                .params(batch,month).query(Integer.class).single()) {
            throw new IllegalStateException("历史核算人数变化");
        }
    }

    private void store(String batch, LocalDate month, long actor, String dimension, long user, BigDecimal score,
                       BigDecimal adjustment, Object totals, List<?> penalties, boolean verify) {
        String key = "actor:" + actor;
        BigDecimal result = PerformanceScorer.finalScore(score,adjustment);
        String detail;
        try {
            detail = json.writeValueAsString(List.of(totals,penalties));
        } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
            throw new IllegalStateException("历史计分依据无法序列化",e);
        }
        if (verify) {
            int matched = db.sql("""
                    SELECT COUNT(*) FROM t_review_legacy_result
                    WHERE archive_batch=? AND month=? AND dimension=? AND user_id=? AND scope_key=?
                    AND base_score=? AND adjustment_score=? AND final_score=? AND detail_checksum=SHA2(?,256)
                    """).params(batch,month,dimension,user,key,score,adjustment,result,detail).query(Integer.class).single();
            if (matched!=1) throw new IllegalStateException("历史分值或计分依据不一致");
            return;
        }
        db.sql("""
                INSERT INTO t_review_legacy_result
                (archive_batch,month,dimension,user_id,scope_key,base_score,adjustment_score,final_score,detail_checksum)
                VALUES (?,?,?,?,?,?,?,?,SHA2(?,256))
                """).params(batch,month,dimension,user,key,score,adjustment,result,detail).update();
        db.sql("""
                INSERT INTO t_review_legacy_fact
                (archive_batch,month,dimension,user_id,source_key,facts,ownership,scope_basis,
                 adjustments,attachment_refs,display_fields)
                SELECT ?,?,?,?,?,CAST(? AS JSON),JSON_ARRAY(?),JSON_OBJECT('viewer',?),
                    COALESCE((SELECT JSON_ARRAYAGG(a.id) FROM t_performance_adjustment a
                        WHERE a.user_id=? AND a.assessment_month=DATE_FORMAT(?,'%Y%m')
                        AND (a.module_type='RD_PROJECT')=(?='TASK')),JSON_ARRAY()),
                    COALESCE((SELECT JSON_ARRAYAGG(rel.file_id) FROM t_performance_adjustment a
                        JOIN t_performance_adjustment_attachment rel ON rel.adjustment_id=a.id
                        WHERE a.user_id=? AND a.assessment_month=DATE_FORMAT(?,'%Y%m')
                        AND (a.module_type='RD_PROJECT')=(?='TASK')),JSON_ARRAY()),
                    JSON_OBJECT('name',u.display_name) FROM t_user u WHERE u.id=?
                """).params(batch,month,dimension,user,key,detail,user,actor,user,month,dimension,user,month,dimension,user).update();
    }
}
