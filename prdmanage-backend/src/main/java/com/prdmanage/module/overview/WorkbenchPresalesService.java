package com.prdmanage.module.overview;

import static com.prdmanage.module.overview.OverviewTypes.*;

import com.prdmanage.common.BusinessClock;
import com.prdmanage.common.CurrentUser;
import com.prdmanage.module.access.ObjectAccessService;
import com.prdmanage.module.system.permission.PermissionService;
import java.time.LocalDate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
class WorkbenchPresalesService {
    private final ObjectAccessService access;
    private final BusinessClock clock;
    private final WorkbenchPresalesReader reader;
    private final WorkbenchPeriodReader periods;
    private final IssueMonthlyTrend monthlyTrend;
    private final PermissionService permissions;

    WorkbenchPresalesService(ObjectAccessService access, BusinessClock clock, WorkbenchPresalesReader reader,
                             WorkbenchPeriodReader periods, IssueMonthlyTrend monthlyTrend,
                             PermissionService permissions) {
        this.access = access;
        this.clock = clock;
        this.reader = reader;
        this.periods = periods;
        this.monthlyTrend = monthlyTrend;
        this.permissions = permissions;
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public WorkbenchPresales load(CurrentUser user, WorkbenchPresalesQuery filters) {
        OverviewQuery.requireView(permissions, user, "PRESALES_SUPPORT", "售前技术支持");
        var page = OverviewQuery.page(filters.pageNum(), filters.pageSize());
        var asOf = clock.now();
        var day = LocalDate.ofInstant(asOf, BusinessClock.BUSINESS_ZONE);
        var query = new OverviewQuery(access, user).put("day", day);
        String scope = "WITH " + CockpitSql.presalesScope(query, null);
        return new WorkbenchPresales(asOf, day, reader.openCount(query, scope), reader.currentByOwner(query, scope),
                periods.load(query, scope, WorkbenchPeriodReader.Source.PRESALES, day),
                monthlyTrend.load(query, scope, "scoped_presales", "proposed_on", "", day),
                reader.recent(query, scope, user.id(), filters.sort(), page));
    }
}
