package com.prdmanage.module.overview;

import static com.prdmanage.module.overview.OverviewTypes.*;

import com.prdmanage.common.ApiException;
import com.prdmanage.common.BusinessClock;
import com.prdmanage.common.CurrentUser;
import com.prdmanage.module.access.ObjectAccessService;
import com.prdmanage.module.access.ObjectKey;
import com.prdmanage.module.access.TargetType;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
class CockpitService {
    private final JdbcClient jdbc;
    private final ObjectAccessService access;
    private final BusinessClock clock;
    private final AlertReader alerts;
    private final IssueCockpitReader issueReader;
    private final PresalesCockpitReader presalesReader;
    private final IssueMonthlyTrend monthlyTrend;
    private final int superOverdueDays;

    CockpitService(JdbcClient jdbc, ObjectAccessService access, BusinessClock clock, AlertReader alerts,
                   IssueCockpitReader issueReader, PresalesCockpitReader presalesReader, IssueMonthlyTrend monthlyTrend,
                   @Value("${prdmanage.cockpit.issue-super-overdue-days}") int superOverdueDays) {
        this.jdbc = jdbc;
        this.access = access;
        this.clock = clock;
        this.alerts = alerts;
        this.issueReader = issueReader;
        this.presalesReader = presalesReader;
        this.monthlyTrend = monthlyTrend;
        if (superOverdueDays < 1) throw new IllegalArgumentException("工单超级预警阈值须为正整数");
        this.superOverdueDays = superOverdueDays;
    }

    public Projects projects(CurrentUser user, ProjectsQuery filters) {
        requireAdmin(user);
        var page = OverviewQuery.page(filters.pageNum(), filters.pageSize());
        var time = clock.now();
        var query = new OverviewQuery(access, user).put("limit", page.size()).put("offset", page.offset());
        String scope = query.projects(null) + """
                , choices AS (
                  SELECT 'RD_PROJECT' project_type,id,project_no code,name FROM rd_projects
                  UNION ALL
                  SELECT 'INTEGRATION_PROJECT',id,project_no,name FROM integration_projects
                )
                """;
        String filter = "";
        if (filters.q() != null && !filters.q().isBlank()) {
            query.put("word", OverviewQuery.like(filters.q()));
            filter = " WHERE (name LIKE :word ESCAPE '!' OR code LIKE :word ESCAPE '!')";
        }
        var list = query.bind(jdbc, scope + "SELECT * FROM choices" + filter
                + " ORDER BY name,project_type,id LIMIT :limit OFFSET :offset").query(ProjectRow.class).list();
        int total = query.bind(jdbc, scope + "SELECT COUNT(*) FROM choices" + filter).query(Integer.class).single();
        return new Projects(time, day(time), COCKPIT_SOURCES, list.stream().map(ProjectRow::option).toList(),
                total, page.num(), page.size());
    }

    public Cockpit overview(CurrentUser user, ProjectQuery filters) {
        requireAdmin(user);
        validateProject(user, filters.projectType(), filters.projectId());
        var now = clock.now();
        var query = query(user, now);
        String work = CockpitSql.work(query, filters);
        String warranty = CockpitSql.warranty(query, work);
        String scope = CockpitSql.alerts(query, warranty, filters);
        String issues = CockpitSql.issueWhere(query, filters);
        var presales = presalesReader.summary(query, CockpitSql.presalesScope(query, filters));
        var metrics = metrics(query, warranty, scope, issues, presales);
        return new Cockpit(now, day(now), COCKPIT_SOURCES, metrics, alerts.prioritized(query, scope),
                memberLoad(query, work), bugs(query, issues));
    }

    public IssueMetrics issueMetrics(CurrentUser user, IssueMetricsQuery filters) {
        requireAdmin(user);
        var project = IssueMetricsFilter.project(filters);
        validateProject(user, project.projectType(), project.projectId());
        var selection = IssueMetricsFilter.parse(filters);
        var ownerNames = ownerNames(selection);
        var now = clock.now();
        var businessDate = day(now);
        var query = query(user, now).put("ownerIds", selection.ownerIds());
        String scope = CockpitSql.issueScope(query, project);
        String owner = IssueCockpitReader.ownerFilter(selection);
        var current = issueReader.current(query, scope);
        var series = issueSeries(query, scope, selection, ownerNames, businessDate, current.overdue());
        return new IssueMetrics(now, businessDate, superOverdueDays, current.overdue(), current.superOverdue(),
                issueReader.byOwner(query, scope, businessDate), issueReader.ownerOptions(query, scope, selection.includeInactive()),
                issueReader.missingEndDateCount(query, scope, owner), series.getFirst().points(), series,
                monthlyTrend.load(query, scope, "scoped_issues", owner, businessDate));
    }

    public PresalesMetrics presalesMetrics(CurrentUser user, IssueMetricsQuery filters) {
        requireAdmin(user);
        var project = IssueMetricsFilter.project(filters);
        validateProject(user, project.projectType(), project.projectId());
        var selection = IssueMetricsFilter.parse(filters);
        var names = ownerNames(selection);
        var now = clock.now();
        var businessDate = day(now);
        var query = query(user, now).put("ownerIds", selection.ownerIds());
        String scope = CockpitSql.presalesScope(query, project);
        String owner = PresalesCockpitReader.ownerFilter(selection);
        var current = presalesReader.summary(query, scope);
        var series = presalesSeries(query, scope, selection, names, businessDate, current.incomplete());
        return new PresalesMetrics(now, businessDate, current.total(), current.incomplete(),
                presalesReader.byOwner(query, scope, businessDate),
                presalesReader.ownerOptions(query, scope, selection.includeInactive()),
                presalesReader.missingEndDateCount(query, scope, owner), series,
                monthlyTrend.load(query, scope, "scoped_presales", owner, businessDate));
    }

    private Map<Long, String> ownerNames(IssueMetricsFilter selection) {
        var names = issueReader.ownerNames(selection.ownerIds());
        if (!selection.legacyOwner() && names.size() != selection.ownerIds().size()) {
            throw OverviewQuery.invalid("所选负责人不存在");
        }
        return names;
    }

    private List<PresalesDailySeries> presalesSeries(OverviewQuery query, String scope, IssueMetricsFilter selection,
                                                    Map<Long, String> names, LocalDate day, int total) {
        query.put("historyStart", day.minusDays(29)).put("historyEnd", day.minusDays(1));
        var series = new ArrayList<PresalesDailySeries>();
        if (selection.includeTotal()) {
            series.add(new PresalesDailySeries("TOTAL", "总数",
                    presalesDaily(presalesReader.daily(query, scope, false), day, total)));
        }
        if (selection.unassigned()) {
            var history = presalesReader.daily(query, scope, true);
            series.add(new PresalesDailySeries("UNASSIGNED", "未分派",
                    presalesDaily(history, day, presalesReader.currentUnassigned(query, scope))));
        }
        if (!selection.ownerIds().isEmpty()) {
            var history = presalesReader.dailyByOwners(query, scope);
            var current = presalesReader.currentByOwners(query, scope);
            for (long id : selection.ownerIds()) {
                var points = presalesDaily(history.getOrDefault(id, List.of()), day, current.getOrDefault(id, 0));
                series.add(new PresalesDailySeries(Long.toString(id), names.get(id), points));
            }
        }
        return series;
    }

    private static List<PresalesDaily> presalesDaily(List<PresalesDaily> history, LocalDate date, int today) {
        var counts = history.stream().collect(Collectors.toMap(PresalesDaily::date, PresalesDaily::incomplete));
        counts.put(date, today);
        return date.minusDays(29).datesUntil(date.plusDays(1))
                .map(day -> new PresalesDaily(day, counts.getOrDefault(day, 0))).toList();
    }

    private List<IssueDailySeries> issueSeries(OverviewQuery query, String scope, IssueMetricsFilter selection,
                                               Map<Long, String> ownerNames, LocalDate day, int total) {
        query.put("historyStart", day.minusDays(29)).put("historyEnd", day.minusDays(1));
        var series = new ArrayList<IssueDailySeries>();
        if (selection.includeTotal()) {
            series.add(new IssueDailySeries("TOTAL", "总数", issueDaily(issueReader.daily(query, scope, false), day, total)));
        }
        if (selection.unassigned()) {
            var history = issueReader.daily(query, scope, true);
            series.add(new IssueDailySeries("UNASSIGNED", "未分派",
                    issueDaily(history, day, issueReader.currentUnassigned(query, scope))));
        }
        if (!selection.ownerIds().isEmpty()) {
            var history = issueReader.dailyByOwners(query, scope);
            var current = issueReader.currentByOwners(query, scope);
            for (long id : selection.ownerIds()) {
                var points = issueDaily(history.getOrDefault(id, List.of()), day, current.getOrDefault(id, 0));
                series.add(new IssueDailySeries(Long.toString(id), ownerNames.getOrDefault(id, "负责人 " + id), points));
            }
        }
        return series;
    }

    private static List<IssueDaily> issueDaily(List<IssueDaily> history, LocalDate date, int today) {
        var counts = history.stream().collect(Collectors.toMap(IssueDaily::date, IssueDaily::overdue));
        counts.put(date, today);
        return date.minusDays(29).datesUntil(date.plusDays(1))
                .map(day -> new IssueDaily(day, counts.getOrDefault(day, 0))).toList();
    }

    public Alerts alerts(CurrentUser user, AlertQuery filters) {
        requireAdmin(user);
        validateProject(user, filters.projectType(), filters.projectId());
        if (filters.ownerId() != null && filters.ownerId() < 1) throw OverviewQuery.invalid("负责人无效");
        if (Boolean.TRUE.equals(filters.unassigned()) && (filters.objectType() != ObjectType.ISSUE || filters.ownerId() != null)) {
            throw OverviewQuery.invalid("未分派仅可筛选工单，且与负责人互斥");
        }
        var page = OverviewQuery.page(filters.pageNum(), filters.pageSize());
        var now = clock.now();
        var query = query(user, now);
        var project = new ProjectQuery(filters.projectType(), filters.projectId());
        String work = CockpitSql.work(query, project);
        var result = alerts.filtered(query, CockpitSql.alerts(query, CockpitSql.warranty(query, work), project), filters, page);
        return new Alerts(now, day(now), COCKPIT_SOURCES, result.counts(), result.page(), result.owners());
    }

    private Metrics metrics(OverviewQuery query, String warranty, String alerts, String issues, PresalesCount presales) {
        var overdue = query.bind(jdbc, warranty + """
                SELECT (SELECT COUNT(*) FROM rd_tasks WHERE planned_end_date<:day) rd_task,
                    (SELECT COUNT(*) FROM integration_tasks WHERE planned_end_date<:day) integration_task
                """).query(TaskCount.class).single();
        var unassigned = query.bind(jdbc, """
                SELECT COALESCE(SUM(i.type='REQUIREMENT'),0) requirement,COALESCE(SUM(i.type='BUG'),0) bug
                FROM t_issue i
                """ + issues + " AND i.status='UNASSIGNED'").query(IssueCount.class).single();
        var health = query.bind(jdbc, alerts + """
                , health AS (
                  SELECT p.id, COALESCE(MAX(CASE a.category
                    WHEN 'OVERDUE' THEN 2 WHEN 'DUE_THIS_WEEK' THEN 1 ELSE 0 END),0) level
                  FROM rd_projects p LEFT JOIN alerts a ON a.project_type='RD_PROJECT' AND a.project_id=p.id
                    AND a.object_type IN ('RD_PROJECT','RD_TASK_PACKAGE','RD_TASK')
                  WHERE p.status='IN_PROGRESS' GROUP BY p.id
                )
                SELECT COALESCE(SUM(level=0),0) healthy,COALESCE(SUM(level=1),0) attention,
                  COALESCE(SUM(level=2),0) high_risk,COUNT(*) total FROM health
                """).query(HealthCount.class).single();
        var warranties = query.bind(jdbc, warranty + """
                SELECT COUNT(*) projects,COALESCE(SUM(device_count),0) devices FROM warranty
                """).query(WarrantyCount.class).single();
        return new Metrics(overdue, unassigned, health, warranties, presales);
    }

    private List<MemberLoad> memberLoad(OverviewQuery query, String work) {
        return query.bind(jdbc, work + """
                , load_tasks AS (
                  SELECT m.user_id owner_id,t.planned_end_date,0 integration
                  FROM rd_tasks t JOIN t_rd_task_participant m ON m.task_id=t.id AND m.role='OWNER'
                  WHERE t.status='IN_PROGRESS'
                  UNION ALL
                  SELECT t.owner_id,t.planned_end_date,1 FROM integration_tasks t WHERE t.status='IN_PROGRESS'
                )
                SELECT u.id owner_id,u.display_name,COUNT(*) total,
                  SUM(t.integration=0) rd_total,COALESCE(SUM(t.integration=0 AND t.planned_end_date<:day),0) rd_overdue,
                  SUM(t.integration=1) integration_total,
                  COALESCE(SUM(t.integration=1 AND t.planned_end_date<:day),0) integration_overdue
                FROM load_tasks t JOIN t_user u ON u.id=t.owner_id
                GROUP BY u.id,u.display_name ORDER BY total DESC,u.id LIMIT 10
                """).query(LoadRow.class).list().stream().map(LoadRow::view).toList();
    }

    private List<ModuleBugs> bugs(OverviewQuery query, String issues) {
        return query.bind(jdbc, """
                SELECT i.module_item_id,COALESCE(d.label,'未归类') module_name,COUNT(*) count
                FROM t_issue i LEFT JOIN t_dictionary_item d ON d.id=i.module_item_id
                """ + issues + """
                  AND i.type='BUG' AND i.status<>'CLOSED' GROUP BY i.module_item_id,d.label
                  ORDER BY count DESC,i.module_item_id IS NULL,i.module_item_id LIMIT 10
                """).query(ModuleBugs.class).list();
    }

    private OverviewQuery query(CurrentUser user, Instant asOf) {
        var day = day(asOf);
        return new OverviewQuery(access, user).put("day", day).put("day90", day.plusDays(90))
                .put("superOverdueDays", superOverdueDays)
                .put("sunday", day.with(TemporalAdjusters.nextOrSame(DayOfWeek.SUNDAY)));
    }

    private void validateProject(CurrentUser user, ProjectType type, Long id) {
        if ((type == null) != (id == null) || id != null && id < 1) {
            throw OverviewQuery.invalid("项目类型和 ID 须同时提供");
        }
        if (id != null && access.requireReadable(user, new ObjectKey(TargetType.valueOf(type.name()), id)).archived()) {
            throw new ApiException(HttpStatus.NOT_FOUND, "RESOURCE_NOT_FOUND", "项目不可用");
        }
    }

    private static void requireAdmin(CurrentUser user) {
        if (!user.systemAdmin()) {
            throw new ApiException(HttpStatus.FORBIDDEN, "OPERATION_FORBIDDEN", "无驾驶舱查看权限");
        }
    }

    private static LocalDate day(Instant now) { return LocalDate.ofInstant(now, BusinessClock.BUSINESS_ZONE); }

    record LoadRow(long ownerId, String displayName, int rdTotal, int rdOverdue, int integrationTotal,
                   int integrationOverdue) {
        MemberLoad view() {
            return new MemberLoad(ownerId, displayName, new LoadValues(rdTotal, rdOverdue),
                    new LoadValues(integrationTotal, integrationOverdue));
        }
    }
}
