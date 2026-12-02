package com.prdmanage.module.performance;

import static com.prdmanage.module.performance.PerformanceTypes.*;
import static com.prdmanage.module.system.permission.PermissionCatalog.*;

import com.prdmanage.common.BusinessClock;
import com.prdmanage.common.CurrentUser;
import com.prdmanage.common.PageResult;
import com.prdmanage.module.access.ObjectAccessService;
import com.prdmanage.module.access.ObjectScopePolicy.SqlScope;
import com.prdmanage.module.access.TargetType;
import com.prdmanage.module.performance.PerformanceMapper.Aggregate;
import com.prdmanage.module.performance.PerformanceMapper.PeopleFilter;
import com.prdmanage.module.system.SystemChecks;
import com.prdmanage.module.system.permission.PermissionService;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
class PerformanceService {

    private static final String MODULE = "PERFORMANCE";
    private static final SqlScope EVERYONE = new SqlScope("1=1", Map.of());
    private static final SqlScope NO_ONE = new SqlScope("1=0", Map.of());

    private final PerformanceMapper mapper;
    private final PermissionService permissions;
    private final ObjectAccessService access;
    private final BusinessClock clock;

    PerformanceService(PerformanceMapper mapper, PermissionService permissions, ObjectAccessService access,
                       BusinessClock clock) {
        this.mapper = mapper;
        this.permissions = permissions;
        this.access = access;
        this.clock = clock;
    }

    public MonthPage list(CurrentUser actor, String month, String q, boolean includeInactive, int pageNum, int pageSize) {
        var period = period(month);
        var page = SystemChecks.page(pageNum, pageSize);
        var filter = people(actor, q, includeInactive, null);
        int count = mapper.countPeople(filter);
        var items = page.offset() < count ? rows(actor, period, filter, page.offset(), page.size()) : List.<Row>of();
        return new MonthPage(period.month(), items, count, pageNum, pageSize);
    }

    public ScoreDetail scoreDetail(CurrentUser actor, long userId, String month) {
        var period = period(month);
        var filter = people(actor, null, true, userId);
        var scope = issueScope(actor);
        var entries = mapper.totals(filter, period, scope, 0, 1);
        var byPerson = entries.stream().findFirst().orElseThrow(SystemChecks::notFound);
        var penalties = mapper.penalties(userId, period, scope).stream()
                .map(issue -> new Penalty(issue, PerformanceScorer.deduction(issue.overdueDays()))).toList();
        return new ScoreDetail(period.month(), period.statEndDate(), userId, byPerson.displayName(),
                score(byPerson.totals()), penalties);
    }

    public PageResult<Issue> issues(CurrentUser actor, long userId, String month, String metricName, int pageNum, int pageSize) {
        var period = period(month);
        var metric = Metric.parse(metricName);
        var page = SystemChecks.page(pageNum, pageSize);
        mapper.person(people(actor, null, true, userId)).orElseThrow(SystemChecks::notFound);
        var scope = issueScope(actor);
        int count = mapper.countIssues(userId, period, scope, metric);
        var items = page.offset() < count ? mapper.issues(userId, period, scope, metric, page) : List.<Issue>of();
        return new PageResult<>(items, count, pageNum, pageSize);
    }

    public List<Row> export(CurrentUser actor, String month, String q, boolean includeInactive, long offset, int limit) {
        return rows(actor, period(month), people(actor, q, includeInactive, null), offset, limit);
    }

    private List<Row> rows(CurrentUser actor, Period period, PeopleFilter filter, long offset, int limit) {
        return mapper.totals(filter, period, issueScope(actor), offset, limit).stream().map(PerformanceService::row).toList();
    }

    private Period period(String month) {
        return Period.of(month, clock.businessDate());
    }

    private PeopleFilter people(CurrentUser actor, String q, boolean includeInactive, Long userId) {
        return new PeopleFilter(SystemChecks.text(q), includeInactive, peopleScope(actor), userId);
    }

    private SqlScope peopleScope(CurrentUser actor) {
        String scope = permissions.effectiveScope(actor, MODULE);
        return switch (scope == null ? "" : scope) {
            case ALL -> EVERYONE;
            case SELF -> new SqlScope("u.id=:performanceActorId", Map.of("performanceActorId", actor.id()));
            case DEPT_ONLY, DEPT_AND_SUB -> departmentScope(permissions.accessibleDepartmentIds(actor.id(), scope));
            default -> NO_ONE;
        };
    }

    private static SqlScope departmentScope(List<Long> departments) {
        return departments.isEmpty() ? NO_ONE
                : new SqlScope("u.department_id IN (:performanceDepartmentIds)", Map.of("performanceDepartmentIds", departments));
    }

    private SqlScope issueScope(CurrentUser actor) {
        return access.scope(actor, TargetType.ISSUE, "i");
    }

    private static Row row(Aggregate aggregate) {
        var totals = aggregate.totals();
        return new Row(aggregate.person(), totals.appliedCount(), totals.carriedOverCount(), totals.totalCount(),
                totals.completedCount(), totals.overdueCompletedCount(), totals.incompleteCount(), score(totals).score());
    }

    private static PerformanceScorer.Score score(Totals totals) {
        return PerformanceScorer.calculate(totals.appliedCount(), totals.completedCount(), totals.overdueDays());
    }
}
