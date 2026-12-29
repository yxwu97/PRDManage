package com.prdmanage.module.performance.review;

import com.fasterxml.jackson.databind.JsonNode;
import com.prdmanage.common.CurrentUser;
import java.time.LocalDate;
import java.util.Map;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;

@Service
public class ReviewFreezeService {
    private final ReviewPublicationMapper db;
    private final ReviewTypes dates;
    private final ReviewAccessPolicy access;
    private final ReviewPeriodService periods;
    private final ReviewInputService input;
    private final ReviewWriteGuard guard;
    private final ReviewRefreshMapper refresh;
    private final ReviewSheetMapper sheets;
    public ReviewFreezeService(ReviewPublicationMapper db,ReviewTypes dates,ReviewAccessPolicy access,ReviewPeriodService periods,
            ReviewInputService input,ReviewWriteGuard guard,ReviewRefreshMapper refresh,ReviewSheetMapper sheets) {
        this.sheets=sheets;
        this.refresh=refresh;
        this.db=db; this.dates=dates; this.access=access; this.periods=periods; this.input=input; this.guard=guard;
    }
    @Transactional(isolation=Isolation.READ_COMMITTED)
    public JsonNode freeze(CurrentUser actor,LocalDate m,Map<String,String> command) {
        access.require(actor,"FREEZE");
        return guard.once(actor,"FREEZE",m.toString(),command.get("requestId"),command,()->{
            var period=periods.writable(m,command.get("revision"));
            periods.requireAligned(m);
            sheets.requireRoster(m,period.revision());
            if (!m.isBefore(dates.current()) || !dates.cutoff(m).equals(period.cutoffDate())
                    || !"READY".equals(period.state()) || !Long.toString(period.version()).equals(command.get("version"))
                    || db.differences(m)>0)
                throw ReviewErrors.conflict("月份未结束、存在待核数据或版本已变更");
            var rules=ReviewRuleSet.resolve(period.ruleVersion());
            var target=periods.scoringRules(period);
            if (rules.expectedDates()!=target.expectedDates() || rules.revised()!=target.revised())
                throw ReviewErrors.recalculate("规则已变化");
            if (!rules.useValidSupport() && !input.load(period.cutoffDate(),rules).complete())
                throw ReviewErrors.conflict("来源覆盖不完整");
            input.verify(period.cutoffDate(),period.sourceWatermarks(),rules);
            int expected=db.members(m);
            int updated=db.freezeSheets(m,period.revision());
            if (updated==0 || updated!=expected) throw ReviewErrors.conflict("人员范围或月表状态不完整");
            db.freezePeriod(m,actor.id());
            refresh.invalidate(m);
            return Map.of("revision",Long.toString(period.revision()),"periodState","FROZEN",
                "version",Long.toString(period.version()+1));
        });
    }
}
