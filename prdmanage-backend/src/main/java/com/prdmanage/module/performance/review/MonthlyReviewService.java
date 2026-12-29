package com.prdmanage.module.performance.review;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.prdmanage.common.CurrentUser;
import java.time.LocalDate;
import java.util.*;
import java.time.YearMonth;
import com.prdmanage.module.performance.review.ReviewAdjustmentService.Edit;
import com.prdmanage.module.performance.review.ReviewAdjustmentChangeMapper.*;
import com.prdmanage.module.performance.review.ReviewTaskSelection.Task;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;

@Service
public class MonthlyReviewService {
    private final ReviewAdjustmentAccess adjustments;
    private final ReviewAdjustmentChangeMapper changes;
    private final ReviewAccessPolicy access;
    private final ReviewPeriodService periods;
    private final ReviewWriteGuard guard;
    private final ReviewMembershipService membership;
    private final ReviewInputService input;
    private final ReviewInputMapper inputs;
    private final ReviewSheetMapper sheets;
    private final ReviewEventService events;
    private final ReviewRevisionMapper scores;
    private final ReviewTypes dates;
    private final ReviewPublicationMapper db;
    private final ReviewRefreshMapper refresh;

    public MonthlyReviewService(ReviewAccessPolicy access,ReviewPeriodService periods,ReviewWriteGuard guard,
            ReviewMembershipService membership,ReviewInputService input,ReviewInputMapper inputs,
            ReviewSheetMapper sheets,ReviewEventService events,ReviewRevisionMapper scores,ReviewTypes dates,ReviewPublicationMapper db,
            ReviewAdjustmentAccess adjustments,ReviewAdjustmentChangeMapper changes,ReviewRefreshMapper refresh) {
        this.refresh=refresh;
        this.access=access; this.periods=periods; this.guard=guard; this.membership=membership;
        this.input=input; this.inputs=inputs; this.sheets=sheets; this.events=events;
        this.scores=scores; this.dates=dates; this.db=db;
        this.adjustments=adjustments; this.changes=changes;
    }

    @Transactional(isolation=Isolation.READ_COMMITTED)
    public JsonNode calculate(CurrentUser actor,LocalDate m,Map<String,String> command) {
        access.require(actor,"CALCULATE");
        return guard.once(actor,"CALCULATE",m.toString(),command.get("requestId"),command,
            ()->publish(actor,periods.writable(m,command.get("revision")),null,null));
    }

    @Transactional(isolation=Isolation.READ_COMMITTED)
    public void publishCurrent(ReviewRefreshTypes.Attempt a) {
        if (!dates.clock().businessDate().equals(a.cutoff())) throw new ReviewInputService.Changed();
        var period=periods.writable(a.month(),Objects.toString(a.revision(),null));
        if (!refresh.running(a) || !a.rule().equals(periods.scoringRules(period).version))
            throw new ReviewInputService.Changed();
        publish(null,period,null,a);
    }

    @Transactional(isolation=Isolation.READ_COMMITTED)
    public JsonNode events(CurrentUser actor,LocalDate m,long id,JsonNode command) {
        String key=ReviewAdjustmentTypes.indicator(command.path("indicator").textValue(),true);
        long revision=ReviewAdjustmentTypes.number(command.path("revision").asText(),true);
        if (ReviewAdjustmentTypes.automatic(key)) throw ReviewErrors.invalid("该指标不能录入事件");
        return edit(actor,m,new Edit(id,revision,key,null,false,command));
    }

    @Transactional(propagation=Propagation.MANDATORY)
    JsonNode edit(CurrentUser actor,LocalDate month,Edit edit) {
        edit.authorize(adjustments,actor,month);
        var result=guard.once(actor,edit.fromList()?"ADJUST":"EVENT",month+"/"+edit.user(),edit.requestId(),edit.body(),
                ()->publish(actor,periods.existing(month,edit.revision(),edit.periodVersion()),edit,null));
        // A retry may return a receipt stored before the caller's scope was narrowed.
        edit.authorize(adjustments,actor,month);
        if (result instanceof ObjectNode receipt && receipt.has("pendingCount") && !adjustments.canSeePeriodTotals(actor)) {
            var visible=receipt.deepCopy();
            visible.remove("pendingCount");
            return visible;
        }
        return result;
    }

    private long lockTarget(CurrentUser actor,LocalDate month,Edit edit) {
        edit.authorize(adjustments,actor,month);
        periods.requireAligned(month);
        long prior=sheets.sheet(month,edit.revision(),edit.user());
        if (!db.lockVersion(prior).equals(edit.body().path("version").asText()))
            throw ReviewErrors.conflict("个人月表已更新");
        sheets.requireEditable(prior);
        return prior;
    }

    private record Candidate(LocalDate month,long revision,ReviewRuleSet rules,LocalDate cutoff,
            Map<Long,String> members,ReviewInputService.Snapshot snapshot,Map<Task,Long> ids,
            Map<ReviewAdjustmentDecision.Key,ReviewAdjustmentDecision> decisions,
            Map<Long,ReviewRevisionMapper.Personal> personal) {
        long newInput(ReviewAdjustmentDecision.Key key) {
            return ids.entrySet().stream().filter(e->e.getKey().sourceType().equals(key.sourceType())
                && e.getKey().sourceKey().equals(key.sourceKey())).map(Map.Entry::getValue).findFirst()
                .orElseThrow(()->ReviewErrors.conflict("任务已变化，请重新核算"));
        }
    }

    private boolean score(Candidate c,long user,long sheet) {
        return scores.score(c.rules,sheet,user,c.members.get(user),ReviewTemplates.members(user,c.members),
            c.snapshot,c.ids,c.decisions,c.personal);
    }

    @FunctionalInterface
    private interface Audit { Receipt append(); }

    private Audit apply(CurrentUser actor,Edit edit,Candidate c,long prior) {
        long user=edit.user(),sheet=sheets.sheet(c.month,c.revision,user);
        var before=changes.summary(prior,edit.key());
        var batch=new Batch(c.month,c.revision,user,edit.key(),sheet,c.cutoff,c.rules.version,actor.id(),
            edit.requestId(),edit.fromList(),before,before.objectNode());
        if (edit.inputId()!=null) {
            var task=changes.task(user,prior,edit.key(),edit.inputId());
            var fixed=ReviewAdjustmentDecision.parse(edit.body(),task.original());
            if (fixed==null && task.fixed()==null) throw ReviewErrors.invalid("本条没有可恢复的核定值");
            c.decisions.put(task.key(),new ReviewAdjustmentDecision(null,fixed));
            return ()->{
                batch.after().setAll(changes.summary(sheet,edit.key()));
                return changes.recordTask(batch,task,c.newInput(task.key()),fixed,edit.description());
            };
        }
        // Score the unchanged group first to isolate the impact of the submitted events.
        if (!edit.fromList()) {
            score(c,user,sheet);
            var baseline=changes.summary(sheet,edit.key());
            batch.after().set("baselineScore",baseline.get("score"));
            batch.after().set("baselineTotal",baseline.get("total"));
            sheets.clearBaseline(sheet);
        }
        var delta=events.apply(sheet,c.members.get(user),edit.body(),edit.fromList(),c.rules);
        return ()->{
            batch.after().setAll(changes.summary(sheet,edit.key()));
            return changes.recordEvents(batch,delta);
        };
    }

    private Object publish(CurrentUser actor,ReviewPeriodMapper.Period period,Edit edit,ReviewRefreshTypes.Attempt attempt) {
        LocalDate month=period.month();
        long revision=period.revision()+1;
        boolean list=edit!=null && edit.fromList();
        long prior=edit==null?0:lockTarget(actor,month,edit);
        var rules=periods.scoringRules(period);
        boolean currentMonth=month.equals(dates.current());
        if (!currentMonth && attempt!=null) throw new ReviewInputService.Changed();
        if (!currentMonth && period.revision()>0 && edit==null)
            periods.authorizeHistory(actor.id(),period);
        boolean historicalEdit=edit!=null && !currentMonth;
        boolean restricted=edit!=null && (historicalEdit || list || !actor.systemAdmin());
        if (edit!=null && !rules.version.equals(period.ruleVersion())) {
            if (historicalEdit) throw ReviewErrors.historyChanged("历史规则已变化");
            throw ReviewErrors.recalculate("规则已变化");
        }
        if (edit!=null && currentMonth && !dates.cutoff(month).equals(period.cutoffDate()))
            throw new ReviewInputService.Changed();
        var cutoff=edit!=null?period.cutoffDate():dates.cutoff(month);
        if (period.revision()>0) sheets.requireRoster(month,period.revision());
        sheets.protectRule(period,rules,false);
        var members=membership.snapshot(month);
        var snapshot=input.load(cutoff,rules);
        if (historicalEdit) {
            if (!input.same(period.sourceWatermarks(),snapshot))
                throw ReviewErrors.historyChanged("历史来源已变化或缺少核算依据");
        } else if (edit!=null) input.requireSame(period.sourceWatermarks(),snapshot);
        var c=new Candidate(month,revision,rules,cutoff,members,snapshot,inputs.save(month,revision,snapshot.tasks()),
            changes.decisions(month,period.revision()),new HashMap<>());
        sheets.create(month,revision,rules.version);
        Audit audit=edit==null?null:apply(actor,edit,c,prior);
        int pending=0;
        for (long id:members.keySet()) {
            // Count each pending sheet once even if both roster and indicator checks remain open.
            boolean sheetReady=score(c,id,sheets.sheet(month,revision,id));
            if (!sheetReady) pending++;
        }
        input.verify(cutoff,snapshot.marks().toString(),rules);
        sheets.protectRule(period,rules,true);
        sheets.protectConfirmed(month,revision,edit==null?null:edit.user(),restricted,
                rules.revised() && edit!=null && edit.inputId()!=null ? edit.key() : null);
        membership.verify(month,members);
        if (edit!=null) {
            edit.authorize(adjustments,actor,month);
            periods.requireAligned(month);
            sheets.requireRoster(month,period.revision());
        }
        Receipt receipt=audit==null?null:audit.append();
        String state=pending==0?"READY":"PENDING";
        if (attempt!=null && !dates.clock().businessDate().equals(attempt.cutoff())
                || currentMonth && !dates.clock().businessDate().equals(cutoff)) throw new ReviewInputService.Changed();
        String marks=snapshot.marks().toString();
        int updated=attempt==null ? db.publish(revision,rules.version,marks,cutoff,state,actor.id(),month,period.version())
                : db.publishRevision(revision,rules.version,marks,cutoff,state,null,month,period.version());
        if (updated!=1)
            throw ReviewErrors.conflict("月表版本冲突");
        if (attempt!=null) refresh.published(attempt,revision);
        else refresh.manual(period,rules.version,cutoff,edit==null?"CALCULATE":list?"ADJUST":"EVENT");
        if (list) return Map.of("revision",Long.toString(revision),"periodVersion",Long.toString(period.version()+1),
            "version","0","state",state,"requestId",edit.requestId(),"indicator",edit.key(),
            "month",YearMonth.from(month).toString(),"userId",Long.toString(edit.user()),
            "changeId",receipt.changeId(),"locator",receipt.locator());
        var result=new LinkedHashMap<String,Object>();
        result.put("revision",Long.toString(revision));
        result.put("version","0");
        result.put("state",state);
        result.put("cutoffDate",cutoff.toString());
        if (edit==null || adjustments.canSeePeriodTotals(actor)) result.put("pendingCount",pending);
        return result;
    }
}
