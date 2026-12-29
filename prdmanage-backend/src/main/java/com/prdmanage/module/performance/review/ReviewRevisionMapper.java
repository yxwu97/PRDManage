package com.prdmanage.module.performance.review;

import com.prdmanage.module.performance.review.MonthlyReviewScorer.*;
import com.prdmanage.module.performance.review.ReviewTaskSelection.ScopedTask;
import com.prdmanage.module.performance.review.ReviewTaskSelection.Task;
import java.math.BigDecimal;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class ReviewRevisionMapper {
    private final JdbcClient db;
    private final JdbcTemplate batch;
    public ReviewRevisionMapper(JdbcClient db,JdbcTemplate batch) { this.db=db; this.batch=batch; }

    public boolean score(ReviewRuleSet rules,long sheet,long user,String role,Set<Long> team,ReviewInputService.Snapshot snapshot,
                         Map<Task,Long> ids) {
        return score(rules,sheet,user,role,team,snapshot,ids,Map.of());
    }

    public boolean score(ReviewRuleSet rules,long sheet,long user,String role,Set<Long> team,ReviewInputService.Snapshot snapshot,
                         Map<Task,Long> ids,Map<ReviewAdjustmentDecision.Key,ReviewAdjustmentDecision> decisions) {
        return score(rules,sheet,user,role,team,snapshot,ids,decisions,new HashMap<>());
    }

    // One cache per candidate revision. It never contains a leader's averaged score.
    record Personal(List<ScopedTask> tasks,Map<String,Score> scores) {}

    boolean score(ReviewRuleSet rules,long sheet,long user,String role,Set<Long> team,ReviewInputService.Snapshot snapshot,
                  Map<Task,Long> ids,Map<ReviewAdjustmentDecision.Key,ReviewAdjustmentDecision> decisions,
                  Map<Long,Personal> personal) {
        if (role==null) return false;
        List<ScopedTask> scoped;
        if (rules.revised()) {
            for (long id:team) personal.computeIfAbsent(id,key -> new Personal(
                    ReviewTaskSelection.adjusted(snapshot.tasks(),Set.of(key),key,decisions,rules.expectedDates()),
                    new HashMap<>()));
            scoped=personal.get(user).tasks();
        } else {
            scoped=ReviewTaskSelection.adjusted(snapshot.tasks(),team,user,decisions,rules.expectedDates());
        }
        linkTasks(sheet,user,scoped,ids);
        return scoreLines(rules,sheet,role,snapshot,scoped,user,team,personal);
    }

    private static Score average(Score own,Set<Long> team,Map<Long,Personal> personal,String indicator) {
        BigDecimal sum=BigDecimal.ZERO;
        for (long id:team) {
            var score=personal.get(id).scores().get(indicator).score();
            if (score==null) return new Score(own.bonus(),own.deduction(),null);
            sum=sum.add(score);
        }
        // Award and deduction columns retain the leader's own inputs for the same-revision evidence.
        return new Score(own.bonus(),own.deduction(),
                sum.divide(BigDecimal.valueOf(team.size()),0,java.math.RoundingMode.FLOOR));
    }

    private void linkTasks(long sheet,long user,List<ScopedTask> scoped,Map<Task,Long> ids) {
        var links=new ArrayList<Object[]>();
        for (var row:scoped) {
            var task=row.task();
            if (!"EXCLUDED".equals(task.state())) links.add(new Object[]{sheet,task.indicator(),ids.get(task),
                task.owners().contains(user)?"SELF":"MEMBER",row.effectiveDeduction(),row.changeId()});
        }
        batch.batchUpdate("""
            INSERT INTO t_review_task(sheet_id,indicator,input_id,scope_reason,effective_deduction,adjustment_change_id)
            VALUES (?,?,?,?,?,?)
            """,links);
    }

    private boolean readRosterAndEvents(long sheet,Map<String,List<Event>> manual,Set<String> zeros) {
        return db.sql("""
            SELECT %s AS roster_pending,e.indicator,e.kind,e.quantity,e.recognized_points,e.status
            FROM t_review_sheet s JOIN t_review_member m ON m.month=s.month AND m.user_id=s.user_id
            LEFT JOIN t_review_event e ON e.sheet_id=s.id WHERE s.id=?
            """.formatted(ReviewMembershipMapper.ROSTER_PENDING)).param(sheet).query(rs->{
                if (!rs.next()) throw ReviewErrors.conflict("月表人员归属记录缺失");
                boolean verified=!rs.getBoolean("roster_pending");
                do {
                    String key=rs.getString("indicator");
                    if (key==null) continue;
                    if ("ZERO".equals(rs.getString("status"))) zeros.add(key);
                    else manual.computeIfAbsent(key,k->new ArrayList<>()).add(
                        new Event(rs.getString("kind"),rs.getInt("quantity"),rs.getBigDecimal("recognized_points")));
                } while (rs.next());
                return verified;
            });
    }

    private boolean scoreLines(ReviewRuleSet rules,long sheet,String role,ReviewInputService.Snapshot snapshot,
                               List<ScopedTask> scoped,long user,Set<Long> team,Map<Long,Personal> personal) {
        Map<String,List<Event>> manual=new HashMap<>();
        Set<String> zeros=new HashSet<>();
        // A pending roster check withholds the final total but does not suppress the new role's lines.
        boolean ready=readRosterAndEvents(sheet,manual,zeros);
        BigDecimal total=BigDecimal.ZERO;
        var lines=new ArrayList<Object[]>();
        for (var row:rules.lines(role)) {
            String indicator=row.indicator();
            BigDecimal base=BigDecimal.valueOf(row.weight()==null?0:row.weight());
            Score result;
            String actual;
            if (Set.of("SUPPORT","RD").contains(indicator)) {
                boolean support="SUPPORT".equals(indicator);
                boolean complete=snapshot.ready(support);
                if (rules.revised()) {
                    // Lead and member roles of one category share the same two task weights.
                    for (long id:team) {
                        var participant=personal.get(id);
                        participant.scores().computeIfAbsent(indicator,k->
                                rules.tasks(support,base,participant.tasks(),complete));
                    }
                    result=personal.get(user).scores().get(indicator);
                } else result=rules.tasks(support,base,scoped,complete);
                var valid=scoped.stream().map(ScopedTask::task).filter(t->indicator.equals(t.indicator())
                    && "INCLUDED".equals(t.state())).toList();
                long completed=valid.stream().filter(t->t.completedOn()!=null).count();
                actual=result.score()==null ? null : "完成 "+completed+"，未完成 "+(valid.size()-completed);
                if (actual!=null && support && rules.expectedDates()) {
                    actual+=valid.isEmpty()?"，完成率无样本":"，完成率 "+completed+"/"+valid.size();
                } else if (actual!=null && !rules.useValidSupport()) actual+="，完成率待核";
                if (rules.revised()) {
                    if (actual!=null) {
                        var totals=MonthlyReviewScorer.totals(support,scoped);
                        actual="本人"+actual+"，完成且有计划 "+totals.planned()+"，实扣 "+totals.deduction().stripTrailingZeros().toPlainString();
                    }
                    if (role.endsWith("_LEAD")) result=average(result,team,personal,indicator);
                }
            } else {
                var events=manual.getOrDefault(indicator,List.of());
                result=rules.manual(indicator,base,events,zeros.contains(indicator));
                if (result.score()==null) actual=null;
                else if (events.isEmpty() && rules.useValidSupport())
                    actual=zeros.contains(indicator)?"已核实为零次":"默认计分";
                else actual=events.stream().mapToLong(Event::quantity).sum()+" 次";
            }
            if (result.score()==null) ready=false;
            else total=total.add(result.score());
            lines.add(new Object[]{sheet,indicator,Integer.valueOf(row.number()),row.category(),row.name(),row.target(),
                actual,row.formula(),row.weight(),row.method(),row.provider(),base,result.bonus(),result.deduction(),
                result.score(),result.score()==null?"PENDING":"READY"});
        }
        batch.batchUpdate("""
            INSERT INTO t_review_line(sheet_id,indicator,ordinal,category,title,target,actual,method,weight,rule_text,
                provider,base,bonus,deduction,score,status) VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)
            """,lines);
        db.sql("UPDATE t_review_sheet SET state=?,total=? WHERE id=?")
            .params(ready?"READY":"PENDING",ready?total:null,sheet).update();
        return ready;
    }
}
