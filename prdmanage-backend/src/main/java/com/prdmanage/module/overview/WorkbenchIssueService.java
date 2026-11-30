package com.prdmanage.module.overview;

import com.prdmanage.common.BusinessClock;
import com.prdmanage.common.CurrentUser;
import com.prdmanage.module.access.ObjectAccessService;
import com.prdmanage.module.overview.OverviewTypes.WorkbenchIssueQuery;
import com.prdmanage.module.overview.OverviewTypes.WorkbenchIssues;
import java.time.LocalDate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
class WorkbenchIssueService {
    private final ObjectAccessService access;
    private final BusinessClock clock;
    private final WorkbenchIssueReader reader;
    private final IssueMonthlyTrend monthlyTrend;

    WorkbenchIssueService(ObjectAccessService access, BusinessClock clock, WorkbenchIssueReader reader,
                          IssueMonthlyTrend monthlyTrend) {
        this.access = access;
        this.clock = clock;
        this.reader = reader;
        this.monthlyTrend = monthlyTrend;
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public WorkbenchIssues load(CurrentUser user, WorkbenchIssueQuery filters) {
        var page = OverviewQuery.page(filters.pageNum(), filters.pageSize());
        var asOf = clock.now();
        var day = LocalDate.ofInstant(asOf, BusinessClock.BUSINESS_ZONE);
        var query = new OverviewQuery(access, user).put("day", day);
        String scope = CockpitSql.issueScope(query, null);
        return new WorkbenchIssues(asOf, day, reader.openCount(query, scope), reader.currentByOwner(query, scope),
                reader.periods(query, scope, day), monthlyTrend.load(query, scope, "scoped_issues", "", day),
                reader.recent(query, scope, user.id(), filters.sort(), page));
    }
}
