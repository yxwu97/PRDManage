package com.prdmanage.module.performance.review;

import java.math.BigDecimal;
import java.util.List;
import com.prdmanage.module.performance.review.ReviewTaskSelection.ScopedTask;
import static java.math.BigDecimal.ZERO;

public final class MonthlyReviewScorer {
    private MonthlyReviewScorer() {}
    public record Score(BigDecimal bonus, BigDecimal deduction, BigDecimal score) {}
    public record Event(String kind, int quantity, BigDecimal recognizedPoints) {}

    public static Score tasks(boolean support, BigDecimal base, List<ReviewTaskSelection.Task> scoped, boolean complete) {
        return adjustedTasks(support,base,scoped.stream().map(t -> ScopedTask.of(t,null)).toList(),complete);
    }

    public static Score adjustedTasks(boolean support, BigDecimal base, List<ScopedTask> scoped, boolean complete) {
        long count = 0, assessable = 0;
        BigDecimal deduction = ZERO;
        for (var row : scoped) {
            var task = row.task();
            if (support == "RD_TASK".equals(task.sourceType())) continue;
            if ("PENDING".equals(task.state())) complete = false;
            if (!"INCLUDED".equals(task.state())) continue;
            count++;
            if (task.plannedOn()!=null) assessable++;
            deduction = deduction.add(row.effectiveDeduction());
        }
        if (!complete) return new Score(ZERO,ZERO,null);
        long bonus = 0;
        if (support && count>0) bonus = Math.min(5,Math.max(0,count-30)/5)
                + (assessable>0 && deduction.signum()==0 ? 5 : 0);
        return weighted(base, BigDecimal.valueOf(bonus), deduction);
    }

    public record TaskTotals(long completed, long planned, BigDecimal deduction) {}

    // Inputs have already been scoped to one employee and deduplicated by source and key.
    public static TaskTotals totals(boolean support, List<ScopedTask> scoped) {
        long completed = 0, planned = 0;
        BigDecimal deduction = ZERO;
        for (var row : scoped) {
            var task = row.task();
            if (support == "RD_TASK".equals(task.sourceType()) || !"INCLUDED".equals(task.state())) continue;
            if (task.completedOn() != null) {
                completed++;
                if (task.plannedOn() != null) planned++;
            }
            if (task.plannedOn() != null) deduction = deduction.add(row.effectiveDeduction());
        }
        return new TaskTotals(completed, planned, deduction);
    }

    static long tier(long count) {
        return Math.min(5, Math.max(0, count - 30) / 5);
    }

    static Score revisedTasks(boolean support, BigDecimal base, List<ScopedTask> scoped, boolean complete) {
        if (!support && (!complete || scoped.stream().anyMatch(row ->
                "RD_TASK".equals(row.task().sourceType()) && "PENDING".equals(row.task().state()))))
            return new Score(ZERO, ZERO, null);
        var totals = totals(support, scoped);
        // In all four fixed templates the primary task indicator is the one weighted at 50.
        long bonus = 0;
        if (base.compareTo(BigDecimal.valueOf(50)) == 0) {
            bonus = tier(totals.completed());
            if (totals.deduction().signum() == 0) bonus += tier(totals.planned());
        }
        var score = weighted(base, BigDecimal.valueOf(bonus), totals.deduction());
        return new Score(score.bonus(), score.deduction(), score.score().setScale(0, java.math.RoundingMode.FLOOR));
    }

    public static Score manual(String indicator, BigDecimal base, List<Event> events, boolean confirmedZero) {
        return manual(indicator,base,events,confirmedZero,false);
    }

    static Score manual(String indicator, BigDecimal base, List<Event> events, boolean confirmedZero, boolean revised) {
        if (confirmedZero && !events.isEmpty()) throw ReviewErrors.invalid("已核零次不能填写事件");
        if (events.isEmpty() && !confirmedZero) return new Score(ZERO,ZERO,null);
        boolean proposal = "PROPOSAL".equals(indicator);
        if (proposal && !revised && events.size()>1) throw ReviewErrors.invalid("提案按月仅核定一次");
        BigDecimal bonus = ZERO, deduction = ZERO;
        for (Event event : events) {
            var value = ReviewIndicatorRules.points(indicator,event);
            if (value.signum() < 0) deduction = deduction.subtract(value);
            else bonus = bonus.add(value);
        }
        return proposal ? new Score(bonus,ZERO,bonus.min(BigDecimal.valueOf(5))) : weighted(base,bonus,deduction);
    }

    private static Score weighted(BigDecimal base, BigDecimal bonus, BigDecimal deduction) {
        var score = base.add(bonus).subtract(deduction).max(ZERO).min(base.add(base));
        return new Score(bonus,deduction,score);
    }
}
