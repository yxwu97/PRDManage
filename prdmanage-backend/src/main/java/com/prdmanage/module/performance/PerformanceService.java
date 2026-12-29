package com.prdmanage.module.performance;

import com.prdmanage.module.performance.review.LegacyPeriodPolicy;
import com.prdmanage.module.performance.review.LegacyReviewReader;

import static com.prdmanage.module.performance.PerformanceEvaluationRules.ADJUSTMENT_MODULE;
import static com.prdmanage.module.performance.PerformanceEvaluationRules.assessmentPeople;
import static com.prdmanage.module.performance.PerformanceEvaluationRules.deduction;
import static com.prdmanage.module.performance.PerformanceEvaluationRules.peopleScope;
import static com.prdmanage.module.performance.PerformanceTypes.*;

import com.prdmanage.common.BusinessClock;
import com.prdmanage.common.CurrentUser;
import com.prdmanage.common.PageResult;
import com.prdmanage.module.access.ObjectKey;
import com.prdmanage.module.access.ObjectScopePolicy;
import com.prdmanage.module.access.ObjectScopePolicy.SqlScope;
import com.prdmanage.module.access.TargetType;
import com.prdmanage.module.performance.PerformanceEvaluationRules.AssessmentPeriod;
import com.prdmanage.module.performance.PerformanceMapper.Aggregate;
import com.prdmanage.module.performance.PerformanceMapper.PeopleFilter;
import com.prdmanage.module.performance.PerformanceMapper.PenaltyRow;
import com.prdmanage.module.performance.PerformanceTaskMapper.TaskAggregate;
import com.prdmanage.module.performance.PerformanceTaskMapper.TaskPenaltyRow;
import com.prdmanage.module.system.SystemChecks;
import com.prdmanage.module.system.permission.PermissionService;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
class PerformanceService {

    private final PerformanceMapper mapper;
    private final PerformanceTaskMapper taskMapper;
    private final PermissionService permissions;
    private final ObjectScopePolicy access;
    private final BusinessClock clock;
    private final LegacyPeriodPolicy policy;
    private final LegacyReviewReader archive;

    PerformanceService(PerformanceMapper mapper, PerformanceTaskMapper taskMapper, PermissionService permissions, ObjectScopePolicy access,
                       BusinessClock clock, LegacyPeriodPolicy policy, LegacyReviewReader archive) {
        this.mapper = mapper;
        this.taskMapper = taskMapper;
        this.permissions = permissions;
        this.access = access;
        this.clock = clock;
        this.policy = policy;
        this.archive = archive;
    }

    public MonthPage<Row> list(CurrentUser actor, String month, String q, boolean includeInactive, boolean includeDeparted,
                               int pageNum, int pageSize) {
        var period = period(month);
        var page = SystemChecks.page(pageNum, pageSize);
        var filter = people(actor, q, includeInactive, includeDeparted, null);
        int count = mapper.countPeople(filter);
        var items = page.offset() < count ? rows(actor, period, filter, page.offset(), page.size()) : List.<Row>of();
        return new MonthPage<>(period.month(), items, count, pageNum, pageSize);
    }

    public MonthPage<TaskRow> tasks(CurrentUser actor, String month, String q, boolean includeInactive,
                                    boolean includeDeparted, int pageNum, int pageSize) {
        var period = period(month);
        var page = SystemChecks.page(pageNum, pageSize);
        var filter = people(actor, q, includeInactive, includeDeparted, null);
        int count = mapper.countPeople(filter);
        var selection = PerformanceMapper.pageOfPeople(filter, page.offset(), page.size());
        var items = page.offset() < count
                ? taskMapper.totals(selection, period, archive.intersect(actor, "RD_TASK", "t_rd_task", "t", access.scope(actor, TargetType.RD_TASK, "t")))
                    .stream().map(PerformanceService::taskRow).toList()
                : List.<TaskRow>of();
        return new MonthPage<>(period.month(), items, count, pageNum, pageSize);
    }

    public PageResult<Person> people(CurrentUser actor, String q, boolean includeInactive, boolean includeDeparted,
                                     int pageNum, int pageSize) {
        var page = SystemChecks.page(pageNum, pageSize);
        var filter = people(actor, q, includeInactive, includeDeparted, null);
        int count = mapper.countPeople(filter);
        var items = page.offset() < count
                ? mapper.people(PerformanceMapper.pageOfPeople(filter, page.offset(), page.size()))
                : List.<Person>of();
        return new PageResult<>(items, count, pageNum, pageSize);
    }

    public ScoreDetail scoreDetail(CurrentUser actor, long userId, String month) {
        var period = period(month);
        var filter = people(actor, null, true, true, userId);
        var scope = issueScope(actor);
        var entries = mapper.totals(PerformanceMapper.pageOfPeople(filter, 0, 1), period, scope);
        var byPerson = entries.stream().findFirst().orElseThrow(SystemChecks::notFound);
        var adjustmentAccess = adjustmentAccess(actor, userId);
        var penalties = mapper.penalties(userId, period, scope).stream()
                .map(row -> penalty(period, row, adjustmentAccess.visible())).toList();
        var calculation = PerformanceScorer.calculate(byPerson.totals());
        var adjustmentScore = byPerson.adjustmentScore();
        var adjustments = adjustmentAccess.visible() ? visibleAdjustments(actor, userId, period, AdjustmentDimension.ISSUE)
                : List.<ScoreAdjustment>of();
        return new ScoreDetail(period.month(), period.statEndDate(), userId, byPerson.displayName(),
                calculation, penalties, adjustmentScore, PerformanceScorer.finalScore(calculation.score(), adjustmentScore),
                PerformanceScorer.MAX_FINAL, byPerson.adjustmentCount(), adjustmentAccess.visible(), adjustmentAccess.inScope(),
                adjustments);
    }

    public TaskScoreDetail taskScoreDetail(CurrentUser actor, long userId, String month) {
        var period = period(month);
        var selection = PerformanceMapper.pageOfPeople(people(actor, null, true, true, userId), 0, 1);
        var scope = archive.intersect(actor, "RD_TASK", "t_rd_task", "t", access.scope(actor, TargetType.RD_TASK, "t"));
        var aggregate = taskMapper.totals(selection, period, scope).stream().findFirst().orElseThrow(SystemChecks::notFound);
        boolean tasksVisible = permissions.hasAction(actor, "RD_TASK", "VIEW");
        var penalties = tasksVisible
                ? taskMapper.penalties(userId, period, scope).stream().map(row -> taskPenalty(period, row)).toList()
                : List.<TaskPenalty>of();
        var calculation = PerformanceScorer.calculateTask(aggregate.overdueDays());
        var adjustments = monthlyAdjustments(actor, aggregate.person(), period, AdjustmentDimension.TASK);
        var finalScore = PerformanceScorer.finalScore(calculation.score(), adjustments.adjustmentScore());
        return new TaskScoreDetail(period.month(), period.statEndDate(), userId, aggregate.displayName(), calculation,
                tasksVisible, penalties, adjustments.adjustmentScore(), finalScore, PerformanceScorer.MAX_FINAL,
                adjustments.adjustmentCount(), adjustments.adjustmentsVisible(), adjustments.adjustmentScopeAllowed(),
                adjustments.items());
    }

    private static TaskPenalty taskPenalty(AssessmentPeriod period, TaskPenaltyRow row) {
        var value = deduction(row.overdueDays());
        return new TaskPenalty(row.taskId(), row.taskNo(), row.name(), row.status(), row.archived(), row.completed(),
                row.plannedEndDate(), row.actualEndDate(), row.overdueDays(), value,
                PerformanceScorer.taskDeductionNote(period, row, value));
    }

    public MonthlyAdjustments monthlyAdjustments(CurrentUser actor, long userId, String month, AdjustmentDimension dimension) {
        var period = period(month);
        var person = mapper.person(people(actor, null, true, true, userId)).orElseThrow(SystemChecks::notFound);
        return monthlyAdjustments(actor, person, period, dimension);
    }

    private MonthlyAdjustments monthlyAdjustments(CurrentUser actor, Person person, AssessmentPeriod period,
                                                  AdjustmentDimension dimension) {
        long userId = person.userId();
        var totals = mapper.adjustmentTotals(userId, period.compactMonth(), dimension);
        var adjustmentAccess = adjustmentAccess(actor, userId);
        var items = adjustmentAccess.visible() ? visibleAdjustments(actor, userId, period, dimension)
                : List.<ScoreAdjustment>of();
        return new MonthlyAdjustments(period.month(), dimension, userId, person.displayName(),
                totals.adjustmentScore(), totals.adjustmentCount(), adjustmentAccess.visible(), adjustmentAccess.inScope(), items);
    }

    private static Penalty penalty(AssessmentPeriod period, PenaltyRow row, boolean adjustmentsVisible) {
        var issue = row.issue();
        var value = deduction(issue.overdueDays());
        return new Penalty(issue, value, PerformanceScorer.deductionNote(period, issue, value), row.adjustmentScore(),
                adjustmentsVisible ? row.adjustmentId() : null);
    }

    private AdjustmentAccess adjustmentAccess(CurrentUser actor, long userId) {
        boolean inScope = mapper.personInScope(userId, archive.intersect(actor, ADJUSTMENT_MODULE, "t_user", "u",
                peopleScope(permissions, actor, ADJUSTMENT_MODULE, "u")));
        return new AdjustmentAccess(permissions.hasAction(actor, ADJUSTMENT_MODULE, "VIEW") && inScope, inScope);
    }

    private List<ScoreAdjustment> visibleAdjustments(CurrentUser actor, long userId, AssessmentPeriod period,
                                                     AdjustmentDimension dimension) {
        return mapper.scoreAdjustments(userId, period.compactMonth(), dimension).stream()
                .map(row -> row.withBusinessVisibility(canReadBusiness(actor, row))).toList();
    }

    private boolean canReadBusiness(CurrentUser actor, ScoreAdjustment row) {
        return row.businessId() != null && row.businessName() != null
                && permissions.hasAction(actor, row.moduleType(), "VIEW")
                && archive.previouslyVisible(actor, row.moduleType(), row.businessId())
                && access.mayRead(actor, new ObjectKey(TargetType.valueOf(row.moduleType()), row.businessId()));
    }

    public PageResult<Issue> issues(CurrentUser actor, long userId, String month, String metricName, int pageNum, int pageSize) {
        var period = period(month);
        var metric = Metric.parse(metricName);
        var page = SystemChecks.page(pageNum, pageSize);
        mapper.person(people(actor, null, true, true, userId)).orElseThrow(SystemChecks::notFound);
        var scope = issueScope(actor);
        int count = mapper.countIssues(userId, period, scope, metric);
        var items = page.offset() < count ? mapper.issues(userId, period, scope, metric, page) : List.<Issue>of();
        return new PageResult<>(items, count, pageNum, pageSize);
    }

    public PageResult<PerformanceTaskMapper.ArchivedTask> archivedTasks(CurrentUser actor, long userId,
            String month, String metric, int pageNum, int pageSize) {
        if (!policy.active() || !permissions.hasAction(actor, "RD_TASK", "VIEW")) {
            throw SystemChecks.notFound();
        }
        var period = period(month);
        mapper.person(people(actor,null,true,true,userId)).orElseThrow(SystemChecks::notFound);
        var scope = archive.intersect(actor, "RD_TASK", "t_rd_task", "t", access.scope(actor, TargetType.RD_TASK,"t"));
        return taskMapper.archived(userId, period, scope, PerformanceEvaluationRules.TaskMetric.parse(metric),
                SystemChecks.page(pageNum,pageSize));
    }

    public List<Row> export(CurrentUser actor, String month, String q, boolean includeInactive, boolean includeDeparted,
                            long offset, int limit) {
        return rows(actor, period(month), people(actor, q, includeInactive, includeDeparted, null), offset, limit);
    }

    private List<Row> rows(CurrentUser actor, AssessmentPeriod period, PeopleFilter filter, long offset, int limit) {
        return mapper.totals(PerformanceMapper.pageOfPeople(filter, offset, limit), period, issueScope(actor))
                .stream().map(PerformanceService::row).toList();
    }

    private AssessmentPeriod period(String month) {
        return policy.resolve(month, clock.businessDate());
    }

    private PeopleFilter people(CurrentUser actor, String q, boolean includeInactive, boolean includeDeparted, Long userId) {
        var base = assessmentPeople(permissions, actor, q, includeInactive, includeDeparted, userId);
        return base.historical(archive, actor);
    }

    private SqlScope issueScope(CurrentUser actor) {
        return archive.intersect(actor, "ISSUE", "t_issue", "i", access.scope(actor, TargetType.ISSUE, "i"));
    }

    private static Row row(Aggregate aggregate) {
        var totals = aggregate.totals();
        var rawScore = PerformanceScorer.calculate(totals).score();
        var adjustmentScore = aggregate.adjustmentScore();
        return new Row(aggregate.person(), totals.appliedCount(), totals.carriedOverCount(), totals.totalCount(),
                totals.completedCount(), totals.overdueCompletedCount(), totals.incompleteCount(), totals.overdueIncompleteCount(),
                rawScore, adjustmentScore, PerformanceScorer.finalScore(rawScore, adjustmentScore));
    }

    private static TaskRow taskRow(TaskAggregate aggregate) {
        var rawScore = PerformanceScorer.taskScore(aggregate.overdueDays());
        var adjustmentScore = aggregate.adjustmentScore();
        return new TaskRow(aggregate.person(), aggregate.totalCount(), aggregate.completedCount(),
                aggregate.overdueCompletedCount(), aggregate.incompleteCount(), aggregate.overdueIncompleteCount(),
                rawScore, adjustmentScore, PerformanceScorer.finalScore(rawScore, adjustmentScore));
    }

    private record AdjustmentAccess(boolean visible, boolean inScope) {
    }
}
