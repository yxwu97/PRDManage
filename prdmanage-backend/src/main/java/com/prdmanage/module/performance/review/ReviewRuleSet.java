package com.prdmanage.module.performance.review;

import java.util.List;
import java.math.BigDecimal;
import com.prdmanage.module.performance.review.MonthlyReviewScorer.*;

/** Published sheets keep the rule used for that revision. */
enum ReviewRuleSet {
    V1("1"), V2("2"), V1E("1E"), V2E("2E"), V3("3");

    final String version;
    ReviewRuleSet(String version) { this.version=version; }

    static ReviewRuleSet resolve(String version) {
        return find(version).orElseThrow(()->ReviewErrors.conflict("当前应用不支持该月的核算规则版本，请先核对配置"));
    }

    static java.util.Optional<ReviewRuleSet> find(String version) {
        return java.util.Arrays.stream(values()).filter(rule->rule.version.equals(version)).findFirst();
    }

    List<ReviewTemplateRow> lines(String role) { return ReviewTemplates.lines(role,expectedDates(),revised()); }

    boolean revised() { return this==V3; }
    boolean useValidSupport() { return this==V2 || this==V2E || revised(); }
    boolean expectedDates() { return this==V1E || this==V2E || revised(); }

    ReviewRuleSet upgrade(boolean valid,boolean expected) {
        if (revised()) return this;
        boolean latest=valid || useValidSupport();
        if (expected || expectedDates()) return latest?V2E:V1E;
        return latest?V2:V1;
    }

    Score tasks(boolean support, BigDecimal base,List<ReviewTaskSelection.ScopedTask> scoped,boolean complete) {
        if (revised()) return MonthlyReviewScorer.revisedTasks(support,base,scoped,complete);
        if (support && useValidSupport()) {
            var valid=scoped.stream().filter(t -> "INCLUDED".equals(t.task().state())).toList();
            return MonthlyReviewScorer.adjustedTasks(true,base,valid,true);
        }
        return MonthlyReviewScorer.adjustedTasks(support,base,scoped,complete);
    }

    Score manual(String key,BigDecimal base,List<Event> events,boolean zero) {
        if (useValidSupport() && events.isEmpty() && !zero)
            return new Score(BigDecimal.ZERO,BigDecimal.ZERO,base);
        return MonthlyReviewScorer.manual(key,base,events,zero,revised());
    }
}
