package com.prdmanage.module.performance.review;

import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.prdmanage.common.ApiException;
import com.prdmanage.module.system.OperationAudit;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.HashMap;
import java.util.Map;
import org.springframework.http.HttpStatus;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;

@Service
public class ReviewPeriodService {
    private final ReviewPublicationMapper db;
    private final ReviewPeriodMapper periods;
    private final ReviewTypes dates;
    private final ReviewRefreshMapper refresh;
    private final LocalDate validTasksFrom;
    private final LocalDate scoringFrom;
    private record Scope(long actor, YearMonth month) {}
    private final Map<Scope,String> historyGrants;
    private final OperationAudit audit;

    public ReviewPeriodService(ReviewPublicationMapper db, ReviewPeriodMapper periods, ReviewTypes dates, ReviewRefreshMapper refresh,
            @Value("${prdmanage.review.valid-tasks-from:}") String validTasksFrom,
            @Value("${prdmanage.review.scoring-from:}") String scoringFrom,
            @Value("${prdmanage.review.history-grants:}") String historyGrants, OperationAudit audit) {
        this.audit=audit;
        this.historyGrants=parseGrants(historyGrants);
        this.db = db;
        this.periods = periods;
        this.dates=dates;
        this.refresh=refresh;
        this.scoringFrom=scoringFrom.isBlank()?null:dates.month(scoringFrom);
        this.validTasksFrom=validTasksFrom.isBlank()?null:dates.month(validTasksFrom);
    }

    private static Map<Scope,String> parseGrants(String configured) {
        if (configured.isBlank()) return Map.of();
        var grants=new HashMap<Scope,String>();
        for (String entry:configured.split(",",-1)) {
            String[] parts=entry.strip().split(":",-1);
            if (parts.length!=3 || !parts[0].matches("[1-9][0-9]{0,18}")
                    || !parts[1].matches("[1-9][0-9]{3}-(0[1-9]|1[0-2])")
                    || !parts[2].matches("[A-Za-z0-9][A-Za-z0-9_.-]{0,63}"))
                throw new IllegalArgumentException("历史回算授权须为人员ID:YYYY-MM:审批编号");
            var scope=new Scope(Long.parseLong(parts[0]),YearMonth.parse(parts[1]));
            if (grants.putIfAbsent(scope,parts[2])!=null)
                throw new IllegalArgumentException("同一人员同月历史回算授权重复");
        }
        return Map.copyOf(grants);
    }

    // Called only for an explicit recalculation under the locked period, in the publication transaction.
    void authorizeHistory(long actor,ReviewPeriodMapper.Period period) {
        var month=YearMonth.from(period.month());
        String approval=historyGrants.get(new Scope(actor,month));
        if (approval==null)
            throw new ApiException(HttpStatus.FORBIDDEN,"REVIEW_DENIED","历史月份回算须另行授权，请先核对影响范围");
        audit.record(actor,"REVIEW_PERIOD",month.getYear()*100L+month.getMonthValue(),"RECALCULATE_HISTORY",
            JsonNodeFactory.instance.objectNode().put("approval",approval).put("month",month.toString())
                .put("fromRevision",Long.toString(period.revision())).put("revision",Long.toString(period.revision()+1)));
    }

    void requireAligned(LocalDate month) {
        if (refresh.rolePending(month))
            throw ReviewErrors.conflict(month.isBefore(dates.current())?"月末角色变化尚未核对，请先按原月核算":"角色变化尚未核对，请等待刷新");
    }

    // An explicit rollout can upgrade a new calculation, never a read, signature or freeze.
    ReviewRuleSet scoringRules(ReviewPeriodMapper.Period period) {
        return scoringRules(period.month(),period.ruleVersion());
    }

    ReviewRuleSet scoringRules(LocalDate month,String version) {
        var cut=periods.cutover();
        var from=cut.expectedFromMonth();
        var approved=cut.scoringFromMonth()!=null ? cut.scoringFromMonth() : scoringFrom;
        var existing=ReviewRuleSet.resolve(version);
        if (approved!=null && !month.isBefore(approved)) return ReviewRuleSet.V3;
        return existing.upgrade(validTasksFrom!=null && !month.isBefore(validTasksFrom),
                from!=null && !month.isBefore(from));
    }

    @Transactional(propagation=Propagation.MANDATORY)
    public ReviewPeriodMapper.Period existing(LocalDate month,long revision,String version) {
        var cut=periods.lockCutover();
        if (!cut.active() || month.isBefore(cut.activationMonth()) || month.isAfter(dates.current()))
            throw ReviewErrors.conflict("不在已启用期间");
        var period=periods.lock(month).orElseThrow(()->ReviewErrors.conflict("请先按月核算"));
        if (revision<=0 || period.revision()!=revision || "FROZEN".equals(period.state())
                || version!=null && !Long.toString(period.version()).equals(version))
            throw ReviewErrors.conflict("月表已冻结或版本过期");
        return period;
    }

    @Transactional(propagation=Propagation.MANDATORY)
    public ReviewPeriodMapper.Period writable(LocalDate month, String revision) {
        var cut = periods.lockCutover();
        if (!cut.active() || month.isBefore(cut.activationMonth()) || month.isAfter(dates.current()))
            throw ReviewErrors.conflict("不在已启用期间");
        if (periods.find(month).isEmpty()) ReviewRuleSet.resolve(cut.ruleVersion());
        db.initialize(month,dates.cutoff(month),cut.ruleVersion());
        var period = periods.lock(month).orElseThrow();
        if ("FROZEN".equals(period.state()) || !(period.revision()==0 && revision==null
                || ReviewTypes.version(period.revision()).equals(revision)))
            throw ReviewErrors.conflict("月表已冻结或版本过期");
        ReviewRuleSet.resolve(period.ruleVersion());
        return period;
    }
}
