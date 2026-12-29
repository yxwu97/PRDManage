package com.prdmanage.module.performance.review;

import java.time.LocalDate;
import java.util.Map;
import org.springframework.stereotype.Component;

@Component
public class ReviewRefreshInputs {
    private final ReviewInputService input;
    private final ReviewSheetMapper sheets;
    private final ReviewMembershipMapper members;

    public ReviewRefreshInputs(ReviewInputService input,ReviewSheetMapper sheets,ReviewMembershipMapper members) {
        this.input=input;
        this.sheets=sheets;
        this.members=members;
    }

    record Comparison(LocalDate cutoff,String rule,Long revision,String marks,long roleSeq,
                      Map<Long,String> target,boolean unchanged) {}

    Comparison compare(ReviewRefreshTypes.Attempt attempt,ReviewPeriodMapper.Period p) {
        var snapshot=input.load(attempt.cutoff(),ReviewRuleSet.resolve(attempt.rule()));
        var target=members.target(attempt.month());
        boolean same=p!=null && p.revision()>0 && attempt.cutoff().equals(p.cutoffDate())
                && attempt.rule().equals(p.ruleVersion()) && input.same(p.sourceWatermarks(),snapshot)
                && target.equals(members.roles(p.month()));
        if (p!=null && p.revision()>0) sheets.requireRoster(p.month(),p.revision());
        return new Comparison(attempt.cutoff(),attempt.rule(),attempt.revision(),snapshot.marks().toString(),
                attempt.roleSeq(),target,same);
    }

    void verifyUnchanged(LocalDate month,Comparison comparison) {
        input.verify(comparison.cutoff(),comparison.marks(),ReviewRuleSet.resolve(comparison.rule()));
        if (!comparison.target().equals(members.target(month))) throw new ReviewInputService.Changed();
    }
}
