package com.prdmanage.module.performance.review;

import com.prdmanage.module.performance.PerformanceEvaluationRules.AssessmentPeriod;
import java.time.LocalDate;
import java.time.YearMonth;
import org.springframework.stereotype.Component;

@Component
public class LegacyPeriodPolicy {
    private final ReviewPeriodMapper periods;
    private final ReviewAccessPolicy access;
    public LegacyPeriodPolicy(ReviewPeriodMapper periods, ReviewAccessPolicy access) {
        this.access = access;
        this.periods = periods;
    }

    public AssessmentPeriod resolve(String value, LocalDate today) {
        var cut = periods.cutover();
        if (!cut.active()) return AssessmentPeriod.of(value, today);
        var last = cut.activationMonth().minusMonths(1);
        var period = AssessmentPeriod.of(value == null ? YearMonth.from(last).toString() : value, today);
        if (period.monthStart().isAfter(last)) throw ReviewErrors.conflict("该月已启用新考核方案");
        return period;
    }

    public boolean readOnly() {
        return !"DISABLED".equals(periods.cutover().state());
    }

    public boolean active() {
        return periods.cutover().active();
    }

    public ReviewAdjustmentTypes.Context context(LocalDate today,com.prdmanage.common.CurrentUser actor,
                                                  boolean canViewAdjustment,boolean canViewReview) {
        boolean duty = access.monthlyAdjustmentEntry(actor);
        if (!canViewAdjustment && !duty) throw ReviewErrors.denied();
        var cut=periods.cutover();
        var start=cut.active()?YearMonth.from(cut.activationMonth()):null;
        return new ReviewAdjustmentTypes.Context(YearMonth.from(today).toString(),cut.state(),
                start==null?null:start.toString(),start==null?null:start.minusMonths(1).toString(),
                cut.active() && (duty || canViewAdjustment && canViewReview),canViewAdjustment,null);
    }

    public void requireWritable() {
        if (readOnly()) throw ReviewErrors.conflict("旧绩效已停止写入");
    }

    public boolean lockReadOnly() {
        return !"DISABLED".equals(periods.lockCutover().state());
    }

    public void lockWritable() {
        if (lockReadOnly()) throw ReviewErrors.conflict("旧绩效已停止写入");
    }
}
