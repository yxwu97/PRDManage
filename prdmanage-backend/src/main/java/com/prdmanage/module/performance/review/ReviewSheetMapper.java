package com.prdmanage.module.performance.review;

import java.time.LocalDate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class ReviewSheetMapper {
    private final JdbcClient db;
    public ReviewSheetMapper(JdbcClient db) { this.db=db; }

    public void create(LocalDate month,long revision,String ruleVersion) {
        db.sql("""
            INSERT INTO t_review_sheet(month,user_id,role_id,revision,rule_version,state,rating,feedback,self_confirmation,approval)
            SELECT m.month,m.user_id,m.role_id,?,?,'PENDING',s.rating,s.feedback,s.self_confirmation,s.approval
            FROM t_review_member m LEFT JOIN t_review_sheet s ON s.month=m.month
              AND s.user_id=m.user_id AND s.revision=? WHERE m.month=? AND m.in_roster=TRUE
            """).params(revision,ruleVersion,revision-1,month).update();
        // Look up the latest sheet first so an empty event set stays empty after a re-entry.
        db.sql("""
            INSERT INTO t_review_event(sheet_id,event_key,indicator,kind,quantity,recognized_points,
                provider,evidence_ref,status,version,description,adjustment_change_id)
            SELECT n.id,e.event_key,e.indicator,e.kind,e.quantity,e.recognized_points,
                e.provider,e.evidence_ref,e.status,e.version,e.description,e.adjustment_change_id
            FROM t_review_sheet n JOIN t_review_event e ON e.sheet_id=(
                SELECT prior.id FROM t_review_sheet prior
                WHERE prior.month=n.month AND prior.user_id=n.user_id AND prior.revision<n.revision
                ORDER BY prior.revision DESC LIMIT 1)
            WHERE n.month=? AND n.revision=?
            """).params(month,revision).update();
    }

    // Compare the business evidence rather than generated sheet/input identifiers.
    public void requireEditable(long sheet) {
        if (!db.sql("SELECT self_confirmation IS NULL AND approval IS NULL FROM t_review_sheet WHERE id=?")
                .param(sheet).query(Boolean.class).single())
            throw ReviewErrors.conflict("个人月表已签字或批准，无法调整");
    }

    public void requireRoster(LocalDate month,long revision) {
        if (db.sql("""
            SELECT EXISTS(SELECT 1 FROM t_review_member m LEFT JOIN t_review_sheet s
              ON s.month=m.month AND s.user_id=m.user_id AND s.revision=?
              WHERE m.month=? AND m.in_roster=TRUE AND (s.id IS NULL OR NOT(s.role_id <=> m.role_id)))
              OR EXISTS(SELECT 1 FROM t_review_sheet s LEFT JOIN t_review_member m
                ON s.month=m.month AND s.user_id=m.user_id AND m.in_roster=TRUE
                WHERE s.month=? AND s.revision=? AND m.user_id IS NULL)
            """).params(revision,month,month,revision).query(Boolean.class).single())
            throw ReviewErrors.recalculate("已发布名单与月表不一致");
    }

    static final class Protected extends com.prdmanage.common.ApiException {
        final String reason;
        Protected() { this(false); }
        Protected(boolean rule) {
            super(org.springframework.http.HttpStatus.CONFLICT,"REVIEW_CONFLICT",
                rule?"规则变更涉及已签字或批准的成绩，本月保留原版":
                "本次修改会影响其他人员或已签批的成绩或依据，请先复核并按月核算。无核算权限时，请联系有核算权限的人员");
            reason=rule?"RULE_PROTECTED":"PROTECTED";
        }
    }

    void protectRule(ReviewPeriodMapper.Period period,ReviewRuleSet target,boolean lock) {
        if (period.revision()==0 || target.version.equals(period.ruleVersion())) return;
        String query="""
            SELECT self_confirmation IS NOT NULL OR approval IS NOT NULL FROM t_review_sheet
            WHERE month=? AND revision=? ORDER BY user_id
            """;
        if (db.sql(lock?query+" FOR UPDATE":query).params(period.month(),period.revision())
                .query(Boolean.class).list().contains(Boolean.TRUE)) throw new Protected(true);
    }

    // Reject known role conflicts before touching the roster. The final evidence check is still required.
    void protectRoles(LocalDate month,java.util.Map<Long,String> target) {
        db.sql("""
            SELECT s.user_id,r.code FROM t_review_period p
            JOIN t_review_sheet s ON s.month=p.month AND s.revision=p.revision
            LEFT JOIN t_review_role r ON r.id=s.role_id
            WHERE p.month=? AND (s.self_confirmation IS NOT NULL OR s.approval IS NOT NULL)
            """).param(month).query((rs,i)->{
                long user=rs.getLong(1);
                if (!target.containsKey(user) || !java.util.Objects.equals(target.get(user),rs.getString(2)))
                    throw new Protected();
                return i;
            }).list();
    }

    public void protectConfirmed(LocalDate month,long revision,Long editedUser,boolean protectOthers) {
        protectConfirmed(month,revision,editedUser,protectOthers,null);
    }

    void protectConfirmed(LocalDate month,long revision,Long editedUser,boolean protectOthers,String editedTask) {
        // A member's deduction can change only the corresponding task average and total of unsigned peers' leaders.
        var signed=db.sql("""
            SELECT prior.id,n.id,prior.user_id,
                IF(? AND prior.self_confirmation IS NULL AND prior.approval IS NULL
                    AND lr.code IN ('SUPPORT_LEAD','RD_LEAD')
                    AND mr.code=REPLACE(lr.code,'_LEAD','_MEMBER'),1,0) AS linked
            FROM t_review_sheet prior
            LEFT JOIN t_review_sheet n ON n.user_id=prior.user_id AND n.month=prior.month AND n.revision=?
            LEFT JOIN t_review_role lr ON lr.id=prior.role_id
            LEFT JOIN t_review_sheet target ON target.month=prior.month AND target.revision=prior.revision AND target.user_id=?
            LEFT JOIN t_review_role mr ON mr.id=target.role_id
            WHERE prior.month=? AND prior.revision=? AND (prior.self_confirmation IS NOT NULL OR prior.approval IS NOT NULL
                OR (? AND prior.user_id<>?))
            """).params(editedTask!=null,revision,editedUser,month,revision-1,protectOthers,editedUser)
            .query((rs,i)->new long[]{rs.getLong(1),rs.getLong(2),rs.getLong(3),rs.getLong(4)}).list();
        if (signed.isEmpty()) return;
        if (signed.stream().anyMatch(pair->pair[1]==0)) throw new Protected();
        var oldIds=signed.stream().map(a->a[0]).toList();
        var newIds=signed.stream().map(a->a[1]).toList();
        var linked=signed.stream().filter(a->a[3]==1).map(a->a[2]).toList();
        if (!fingerprint(oldIds,linked,editedTask).equals(fingerprint(newIds,linked,editedTask)))
            throw new Protected();
    }

    private Object fingerprint(java.util.List<Long> ids,java.util.List<Long> linked,String indicator) {
        String total=linked.isEmpty()?"s.total":"IF(s.user_id IN (:linked),NULL,s.total)";
        String score=linked.isEmpty()?"l.score":"IF(s.user_id IN (:linked) AND l.indicator=:indicator,NULL,l.score)";
        var params=new java.util.HashMap<String,Object>();
        params.put("ids",ids);
        params.put("linked",linked);
        params.put("indicator",indicator);
        return java.util.List.of(
            db.sql("""
                SELECT user_id,role_id,rule_version,state,%s AS total,rating,feedback,self_confirmation,approval
                FROM t_review_sheet s WHERE id IN (:ids) ORDER BY user_id
                """.formatted(total)).params(params).query().listOfRows(),
            db.sql("""
                SELECT s.user_id,l.indicator,l.base,l.bonus,l.deduction,%s AS score,l.actual,l.status FROM t_review_line l
                JOIN t_review_sheet s ON s.id=l.sheet_id WHERE s.id IN (:ids) ORDER BY s.user_id,l.indicator
                """.formatted(score)).params(params).query().listOfRows(),
            // A new participant or a different personal contribution also changes signed evidence
            // when the rounded average happens to stay the same.
            db.sql("""
                SELECT s.user_id AS leader_id,p.user_id,l.indicator,l.score
                FROM t_review_sheet s JOIN t_review_role lr ON lr.id=s.role_id
                JOIN t_review_sheet p ON p.month=s.month AND p.revision=s.revision
                JOIN t_review_role mr ON mr.id=p.role_id AND mr.code=REPLACE(lr.code,'_LEAD','_MEMBER')
                JOIN t_review_line l ON l.sheet_id=p.id AND l.indicator IN ('SUPPORT','RD')
                WHERE s.id IN (:ids) AND lr.code IN ('SUPPORT_LEAD','RD_LEAD')
                    AND s.rule_version=:version AND (s.self_confirmation IS NOT NULL OR s.approval IS NOT NULL)
                ORDER BY s.user_id,p.user_id,l.indicator
                """).param("ids",ids).param("version",ReviewRuleSet.V3.version).query().listOfRows(),
            db.sql("""
                SELECT s.user_id,e.event_key,e.indicator,e.kind,e.quantity,e.recognized_points,e.provider,e.evidence_ref,
                    e.description,e.status,e.version,e.adjustment_change_id FROM t_review_event e JOIN t_review_sheet s ON s.id=e.sheet_id
                WHERE s.id IN (:ids) ORDER BY s.user_id,e.indicator,e.event_key
                """).param("ids",ids).query().listOfRows(),
            db.sql("""
                SELECT s.user_id AS employee,t.indicator,t.scope_reason,i.source_type,i.source_key,i.fact_id,
                    t.adjustment_change_id,IF(i.state='INCLUDED',COALESCE(t.effective_deduction,i.overdue_days*0.50),NULL) AS amount,
                    IF(i.fact_id IS NULL,i.source_version,NULL) AS rd_version,i.state,i.planned_on,
                    i.completed_on,i.overdue_days,i.reason,i.label,o.user_id
                FROM t_review_task t JOIN t_review_input i ON i.id=t.input_id
                JOIN t_review_sheet s ON s.id=t.sheet_id LEFT JOIN t_review_owner o ON o.input_id=i.id
                WHERE s.id IN (:ids) ORDER BY s.user_id,i.source_type,i.source_key,o.user_id
                """).param("ids",ids).query().listOfRows());
    }

    public void clearBaseline(long sheet) {
        db.sql("DELETE FROM t_review_task WHERE sheet_id=?").param(sheet).update();
        db.sql("DELETE FROM t_review_line WHERE sheet_id=?").param(sheet).update();
    }

    public long sheet(LocalDate m,long revision,long user) {
        return db.sql("SELECT id FROM t_review_sheet WHERE month=? AND revision=? AND user_id=?")
            .params(m,revision,user).query(Long.class).optional().orElseThrow(ReviewErrors::missing);
    }
}
