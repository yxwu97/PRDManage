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
class WorkbenchRdService {
    private final ObjectAccessService access;
    private final BusinessClock clock;
    private final WorkbenchRdReader reader;
    private final WorkbenchPeriodReader periods;
    private final IssueMonthlyTrend monthlyTrend;
    private final PermissionService permissions;

    WorkbenchRdService(ObjectAccessService access, BusinessClock clock, WorkbenchRdReader reader,
                       WorkbenchPeriodReader periods, IssueMonthlyTrend monthlyTrend, PermissionService permissions) {
        this.access = access;
        this.clock = clock;
        this.reader = reader;
        this.periods = periods;
        this.monthlyTrend = monthlyTrend;
        this.permissions = permissions;
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public WorkbenchRd load(CurrentUser user, WorkbenchRdQuery filters) {
        OverviewQuery.requireView(permissions, user, "RD_PROJECT", "研发项目");
        OverviewQuery.requireView(permissions, user, "RD_TASK", "研发任务");
        var page = OverviewQuery.page(filters.pageNum(), filters.pageSize());
        var asOf = clock.now();
        var day = LocalDate.ofInstant(asOf, BusinessClock.BUSINESS_ZONE);
        var query = new OverviewQuery(access, user).put("businessDate", day);
        String scope = CockpitSql.rdTaskScope(query, null);
        var projects = reader.activeProjects(query, scope);
        return new WorkbenchRd(asOf, day, projects.size(), projects, reader.uncompletedCount(query, scope),
                reader.currentByOwner(query, scope), periods.load(query, scope, WorkbenchPeriodReader.Source.RD_TASK, day),
                monthlyTrend.load(query, scope, "scoped_rd_tasks", "created_on", "", day),
                reader.recent(query, scope, user.id(), filters.sort(), page));
    }
}
