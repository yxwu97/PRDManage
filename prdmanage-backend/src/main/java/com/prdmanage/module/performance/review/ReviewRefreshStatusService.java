package com.prdmanage.module.performance.review;

import static com.prdmanage.module.performance.review.ReviewRefreshTypes.*;

import com.prdmanage.common.CurrentUser;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.Set;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly=true,isolation=org.springframework.transaction.annotation.Isolation.REPEATABLE_READ)
public class ReviewRefreshStatusService {
    private final ReviewRefreshMapper refresh;
    private final ReviewTypes dates;
    private final ReviewPeriodMapper periods;
    private final ReviewAccessStamp stamps;
    private static final Set<String> CLOSED_ONLY=Set.of("RATING","FEEDBACK","SELF_CONFIRMATION","APPROVAL");

    public ReviewRefreshStatusService(ReviewRefreshMapper refresh,ReviewTypes dates,ReviewPeriodMapper periods,
                                      ReviewAccessStamp stamps) {
        this.refresh=refresh;
        this.dates=dates;
        this.periods=periods;
        this.stamps=stamps;
    }

    public String serverMonth() { return YearMonth.from(dates.current()).toString(); }

    public boolean rolePending(LocalDate month) { return refresh.rolePending(month); }

    List<String> permitted(LocalDate month,List<String> actions) {
        if (rolePending(month)) return actions.stream().filter("CALCULATE"::equals).toList();
        return month.isBefore(dates.current())?actions:actions.stream().filter(a->!CLOSED_ONLY.contains(a)).toList();
    }

    public Live live(LocalDate month,ReviewPeriodMapper.Period period) {
        if (!month.equals(dates.current())) return null;
        var cut=periods.cutover();
        if (!cut.active() || month.isBefore(cut.activationMonth()) || period!=null && "FROZEN".equals(period.state())) return null;
        boolean published=period!=null && period.revision()>0;
        var state=refresh.find(month);
        LocalDate cutoff=published?period.cutoffDate():dates.cutoff(month);
        if (state==null) return new Live("WAITING",cutoff,null,null,null,null,"0");
        boolean same=published && Long.valueOf(period.revision()).equals(state.publishedRevision());
        String status=state.state();
        if ("CURRENT".equals(status) && (!same || !dates.cutoff(month).equals(cutoff)
                || state.appliedRoleSeq()!=state.roleSeq())) status="WAITING";
        return new Live(status,cutoff,state.checkedAt(),same?state.publishedAt():null,
                state.lastSuccessAt(),state.reasonCode(),Long.toString(state.attemptSeq()));
    }

    // Called within the list's read transaction so the stamp covers precisely its source rows.
    String accessStamp(CurrentUser actor,LocalDate month,long revision) {
        return stamps.require(actor,month,periods.cutover(),revision,null).current();
    }

    public Status status(CurrentUser actor,LocalDate month,Long previousRevision) {
        var p=periods.find(month).orElse(null);
        var stamp=stamps.require(actor,month,periods.cutover(),p==null?0:p.revision(),previousRevision);
        boolean published=p!=null && p.revision()>0;
        return new Status(serverMonth(),YearMonth.from(month).toString(),
                published?Long.toString(p.revision()):null,published?Long.toString(p.version()):null,
                stamp.current(),stamp.previous(),live(month,p),rolePending(month));
    }
}
