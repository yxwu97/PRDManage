package com.prdmanage.module.overview;

import static com.prdmanage.module.overview.OverviewTypes.*;

import com.prdmanage.common.BusinessClock;
import com.prdmanage.common.CurrentUser;
import com.prdmanage.module.access.ObjectAccessService;
import com.prdmanage.module.system.permission.PermissionService;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
class RdTaskCockpitService {
    private final ObjectAccessService access;
    private final BusinessClock clock;
    private final RdTaskCockpitReader reader;
    private final IssueCockpitReader owners;
    private final IssueMonthlyTrend monthlyTrend;
    private final PermissionService permissions;
    private final int superOverdueDays;

    RdTaskCockpitService(ObjectAccessService access, BusinessClock clock, RdTaskCockpitReader reader,
                        IssueCockpitReader owners, IssueMonthlyTrend monthlyTrend, PermissionService permissions,
                        @Value("${prdmanage.cockpit.issue-super-overdue-days}") int superOverdueDays) {
        this.access = access;
        this.clock = clock;
        this.reader = reader;
        this.owners = owners;
        this.monthlyTrend = monthlyTrend;
        this.permissions = permissions;
        this.superOverdueDays = superOverdueDays;
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public RdTaskMetrics load(CurrentUser user, IssueMetricsQuery filters) {
        OverviewQuery.requireView(permissions, user, "COCKPIT", "管理驾驶舱");
        OverviewQuery.requireView(permissions, user, "RD_TASK", "研发任务");
        var project = IssueMetricsFilter.project(filters);
        OverviewQuery.requireProject(access, user, project);
        var selection = IssueMetricsFilter.parse(filters);
        var ownerNames = owners.ownerNames(selection.ownerIds());
        if (ownerNames.size() != selection.ownerIds().size()) {
            throw OverviewQuery.invalid("所选负责人不存在");
        }
        var asOf = clock.now();
        var day = LocalDate.ofInstant(asOf, BusinessClock.BUSINESS_ZONE);
        var query = new OverviewQuery(access, user).put("businessDate", day).put("ownerIds", selection.ownerIds())
                .put("monthStart", day.withDayOfMonth(1)).put("superOverdueDays", superOverdueDays)
                .put("historyStart", day.minusDays(29));
        String scope = CockpitSql.rdTaskScope(query, project);
        var current = reader.current(query, scope);
        var series = dailySeries(day, selection, ownerNames, reader.daily(query, scope, selection));
        return new RdTaskMetrics(asOf, day, superOverdueDays, current.overdue(), current.superOverdue(),
                current.monthCompleted(), current.inProgressCount(), current.uncompletedCount(),
                reader.byOwner(query, scope), reader.ownerOptions(query, scope, selection.includeInactive()),
                reader.missingEndDateCount(query, scope, selection), series.getFirst().points(), series,
                monthlyTrend.load(query, scope, "scoped_rd_tasks", "created_on",
                        RdTaskCockpitReader.ownerFilter(selection, "i"), day));
    }

    private static List<IssueDailySeries> dailySeries(LocalDate day, IssueMetricsFilter selection, Map<Long, String> names,
                                                     Map<String, Map<LocalDate, Integer>> counts) {
        var series = new ArrayList<IssueDailySeries>();
        if (selection.includeTotal()) series.add(series("TOTAL", "总数", day, counts));
        if (selection.unassigned()) series.add(series("UNASSIGNED", "未分派", day, counts));
        for (long ownerId : selection.ownerIds()) {
            series.add(series(Long.toString(ownerId), names.get(ownerId), day, counts));
        }
        return series;
    }

    private static IssueDailySeries series(String key, String label, LocalDate day,
                                          Map<String, Map<LocalDate, Integer>> counts) {
        var points = counts.getOrDefault(key, Map.of());
        return new IssueDailySeries(key, label, day.minusDays(29).datesUntil(day.plusDays(1))
                .map(date -> new IssueDaily(date, points.getOrDefault(date, 0))).toList());
    }
}
