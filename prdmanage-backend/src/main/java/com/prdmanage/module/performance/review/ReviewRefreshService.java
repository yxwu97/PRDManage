package com.prdmanage.module.performance.review;

import com.prdmanage.common.ApiException;
import com.prdmanage.module.performance.review.ReviewRefreshTypes.Attempt;
import java.time.LocalDate;
import java.util.Objects;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/** Called only from the single active review worker. No read endpoint enters this class. */
@Service
public class ReviewRefreshService {
    private final ReviewPeriodMapper periods;
    private final ReviewPeriodService policy;
    private final ReviewTypes dates;
    private final ReviewRefreshMapper attempts;
    private final ReviewRefreshInputs inputs;
    private final MonthlyReviewService monthly;
    private final TransactionTemplate tx;
    private ReviewRefreshInputs.Comparison blocked;
    private String blockedReason;
    private int failures;

    public ReviewRefreshService(ReviewPeriodMapper periods,ReviewPeriodService policy,ReviewTypes dates,
            ReviewRefreshMapper attempts,ReviewRefreshInputs inputs,MonthlyReviewService monthly,PlatformTransactionManager tm) {
        this.periods=periods;
        this.policy=policy;
        this.dates=dates;
        this.attempts=attempts;
        this.inputs=inputs;
        this.monthly=monthly;
        tx=new TransactionTemplate(tm);
        tx.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
    }

    public void recover() {
        for(var row:attempts.interrupted()) {
            tx.executeWithoutResult(status->{
                // Only pre-V35 crashes lack context. A null old revision alone is a valid first attempt.
                var cutoff=row.attemptCutoff();
                var rule=row.attemptRule();
                var old=row.attemptOldRevision();
                if (cutoff==null || rule==null) {
                    var p=periods.find(row.month()).orElse(null);
                    cutoff=p==null?row.month():p.cutoffDate();
                    rule=p==null?periods.cutover().ruleVersion():p.ruleVersion();
                    old=row.publishedRevision();
                }
                var a=new Attempt(row.month(),row.attemptSeq(),row.startedAt(),"RUNNING","RECOVERY",old,cutoff,rule,row.roleSeq());
                attempts.finish(a,"FAILED","INTERRUPTED",0,true);
            });
        }
    }

    private record Work(Attempt attempt,ReviewPeriodMapper.Period period) {}

    private Work begin(LocalDate month) {
        var cut=periods.lockCutover();
        if (!cut.active() || month.isBefore(cut.activationMonth()) || !month.equals(dates.current())) return null;
        var p=periods.lock(month).orElse(null);
        if (p!=null && "FROZEN".equals(p.state())) return null;
        String rule=p==null?cut.ruleVersion():p.ruleVersion();
        // Claim the attempt even for an unsupported version. Input comparison then records a visible failure.
        if (ReviewRuleSet.find(rule).isPresent()) rule=policy.scoringRules(month,rule).version;
        var attempt=attempts.claim(month,p==null || p.revision()==0?null:p.revision(),dates.cutoff(month),rule,"AUTO");
        return attempt==null?null:new Work(attempt,p);
    }

    private boolean expired(Attempt a,ReviewPeriodMapper.Period original) {
        if (!dates.clock().businessDate().equals(a.cutoff()) || !attempts.running(a)) return true;
        var p=periods.find(a.month()).orElse(null);
        return p==null?original!=null:original==null || original.version()!=p.version() || original.revision()!=p.revision();
    }

    /** true requests an immediate new check after an obsolete read or successful publication. */
    public boolean check() {
        LocalDate month=dates.current();
        if (!periods.cutover().active()) return false;
        Work work=tx.execute(status->begin(month));
        if (work==null) return false;
        var a=work.attempt();
        ReviewRefreshInputs.Comparison comparison=null;
        try {
            comparison=inputs.compare(a,work.period());
            if (expired(a,work.period())) return discard(a);
            if (comparison.unchanged()) {
                acknowledge(work,comparison);
                failures=0;
                blocked=null;
                return false;
            }
            if ("BLOCKED".equals(a.prior()) && Objects.equals(blocked,comparison)) {
                tx.executeWithoutResult(status->attempts.finish(a,"BLOCKED",blockedReason,0,false));
                return false;
            }
            monthly.publishCurrent(a);
            failures=0;
            blocked=null;
            return true;
        } catch (RuntimeException ex) {
            if (ex instanceof ReviewInputService.Changed || expired(a,work.period())) return discard(a);
            boolean protectedResult=ex instanceof ReviewSheetMapper.Protected;
            if (ex instanceof ReviewSheetMapper.Protected protection) {
                blocked=comparison;
                blockedReason=protection.reason;
            }
            String reason=protectedResult?blockedReason:ex instanceof ApiException?"REVIEW_CONFLICT":"REFRESH_FAILED";
            int wait=protectedResult?0:10*Math.min(3,++failures);
            tx.executeWithoutResult(status->attempts.finish(a,protectedResult?"BLOCKED":"FAILED",reason,wait,true));
            return false;
        }
    }

    private void acknowledge(Work work,ReviewRefreshInputs.Comparison comparison) {
        var a=work.attempt();
        tx.executeWithoutResult(status->{
            // Even if two transfers cancel out, acknowledging them reopens protected actions.
            if (attempts.rolePending(a.month())) {
                var cut=periods.lockCutover();
                var p=periods.lock(a.month()).orElseThrow(ReviewInputService.Changed::new);
                if (!cut.active() || p.version()!=work.period().version() || "FROZEN".equals(p.state())
                        || !attempts.running(a)) throw new ReviewInputService.Changed();
                inputs.verifyUnchanged(a.month(),comparison);
            }
            if (!a.cutoff().equals(dates.clock().businessDate()) || !attempts.unchanged(a))
                throw new ReviewInputService.Changed();
        });
    }

    private boolean discard(Attempt a) {
        tx.executeWithoutResult(status->attempts.finish(a,"WAITING","INPUT_CHANGED",0,false));
        return true;
    }
}
