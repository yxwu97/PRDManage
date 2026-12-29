package com.prdmanage.module.performance;

import com.prdmanage.module.performance.review.LegacyPeriodPolicy;
import com.prdmanage.module.performance.review.LegacyReviewReader;

import static com.prdmanage.module.performance.PerformanceEvaluationRules.assessmentPeople;
import static com.prdmanage.module.performance.PerformanceScorer.finalScore;
import static com.prdmanage.module.performance.PerformanceTypes.*;

import com.prdmanage.common.BusinessClock;
import com.prdmanage.common.CurrentUser;
import com.prdmanage.module.access.ObjectScopePolicy;
import com.prdmanage.module.access.TargetType;
import com.prdmanage.module.performance.PerformanceEvaluationRules.AssessmentPeriod;
import com.prdmanage.module.performance.PerformanceMapper.SqlQuery;
import com.prdmanage.module.system.SystemChecks;
import com.prdmanage.module.system.permission.PermissionService;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
class PerformanceAnalysisService {

    private static final int TREND_MONTHS = 12;
    private static final int COMPARISON_MONTHS = 6;

    private final PerformanceMapper mapper;
    private final PerformanceTaskMapper tasks;
    private final PermissionService permissions;
    private final ObjectScopePolicy access;
    private final BusinessClock clock;
    private final LegacyPeriodPolicy policy;
    private final LegacyReviewReader archive;

    PerformanceAnalysisService(PerformanceMapper mapper, PerformanceTaskMapper tasks, PermissionService permissions,
                               ObjectScopePolicy access, BusinessClock clock, LegacyPeriodPolicy policy, LegacyReviewReader archive) {
        this.mapper = mapper;
        this.tasks = tasks;
        this.permissions = permissions;
        this.access = access;
        this.clock = clock;
        this.policy = policy;
        this.archive = archive;
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Analysis analyze(CurrentUser actor, AnalysisQuery query) {
        var today = clock.businessDate();
        var period = policy.resolve(query.month(), today);
        var endMonth = YearMonth.from(period.monthStart());
        var trendMonths = IntStream.range(0, TREND_MONTHS)
                .mapToObj(index -> endMonth.minusMonths(TREND_MONTHS - 1L - index)).toList();
        var labels = trendMonths.stream().map(YearMonth::toString).toList();
        var selectedIds = new LinkedHashSet<>(query.trendUserIds());
        if (query.compareUserId() != null) selectedIds.add(query.compareUserId());
        if (selectedIds.isEmpty()) {
            return new Analysis(query.dimension(), period.statEndDate(), !period.started(), labels, List.of(), null);
        }

        var filter = assessmentPeople(permissions, actor, null, query.includeInactive(), query.includeDeparted(), null).historical(archive, actor);
        var selection = PerformanceMapper.selectedPeople(filter, List.copyOf(selectedIds));
        var people = mapper.people(selection).stream().collect(Collectors.toMap(Person::userId, Function.identity()));
        if (people.size() != selectedIds.size()) throw SystemChecks.notFound();
        if (!period.started()) {
            return new Analysis(query.dimension(), period.statEndDate(), true, labels, List.of(), null);
        }

        var current = trendMonths.subList(TREND_MONTHS - COMPARISON_MONTHS, TREND_MONTHS);
        var previous = current.stream().map(month -> month.minusYears(1)).toList();
        var requestedMonths = requestedMonths(query, trendMonths, current, previous);
        var scores = scores(actor, query.dimension(), selection, requestedMonths, today);
        var trends = query.trendUserIds().stream()
                .map(id -> new Trend(people.get(id), points(trendMonths, scores, id))).toList();
        var compareId = query.compareUserId();
        var comparison = compareId == null ? null : new Comparison(people.get(compareId),
                points(current, scores, compareId), points(previous, scores, compareId));
        return new Analysis(query.dimension(), period.statEndDate(), false, labels, trends, comparison);
    }

    private static Set<YearMonth> requestedMonths(AnalysisQuery query, List<YearMonth> trendMonths,
                                                   List<YearMonth> current, List<YearMonth> previous) {
        var months = new LinkedHashSet<YearMonth>();
        if (!query.trendUserIds().isEmpty()) months.addAll(trendMonths);
        if (query.compareUserId() != null) {
            months.addAll(current);
            months.addAll(previous);
        }
        return months;
    }

    private Map<YearMonth, Map<Long, BigDecimal>> scores(CurrentUser actor, Dimension dimension, SqlQuery people,
                                                         Set<YearMonth> months, LocalDate today) {
        var issueScope = dimension == Dimension.TASK ? null : archive.intersect(actor, "ISSUE", "t_issue", "i", access.scope(actor, TargetType.ISSUE, "i"));
        var taskScope = dimension == Dimension.ISSUE ? null : archive.intersect(actor, "RD_TASK", "t_rd_task", "t", access.scope(actor, TargetType.RD_TASK, "t"));
        var byMonth = new HashMap<YearMonth, Map<Long, BigDecimal>>();
        for (YearMonth month : months) {
            var period = AssessmentPeriod.forMonth(month, today);
            var totals = new HashMap<Long, BigDecimal>();
            if (issueScope != null) {
                mapper.totals(people, period, issueScope).forEach(row -> totals.put(row.userId(),
                        finalScore(PerformanceScorer.calculate(row.totals()).score(), row.adjustmentScore())));
            }
            if (taskScope != null) {
                tasks.totals(people, period, taskScope).forEach(row -> totals.merge(row.userId(),
                        finalScore(PerformanceScorer.taskScore(row.overdueDays()), row.adjustmentScore()), BigDecimal::add));
            }
            byMonth.put(month, totals);
        }
        return byMonth;
    }

    private static List<Point> points(List<YearMonth> months, Map<YearMonth, Map<Long, BigDecimal>> scores, long personId) {
        return months.stream().map(month -> new Point(month.toString(), scores.get(month).get(personId))).toList();
    }
}
