package com.prdmanage.module.analytics;

import static com.prdmanage.module.analytics.AnalyticsTypes.*;

import com.prdmanage.common.BusinessClock;
import com.prdmanage.common.CurrentUser;
import com.prdmanage.module.access.TargetType;
import com.prdmanage.module.analytics.AnalyticsMapper.Subject;
import java.time.YearMonth;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.TreeSet;
import java.util.stream.IntStream;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
class AnalyticsService {
    private final BusinessClock clock;
    private final AnalyticsMapper mapper;

    AnalyticsService(BusinessClock clock, AnalyticsMapper mapper) {
        this.clock = clock;
        this.mapper = mapper;
    }

    public IssueRanking projectIssues(CurrentUser actor, ProjectDimension dimension, RankingSort sort) {
        return ranking(actor, Subject.ISSUE, TargetType.valueOf(dimension.name()), sort);
    }

    public IssueRanking productIssues(CurrentUser actor, ProductDimension dimension, RankingSort sort) {
        return ranking(actor, Subject.ISSUE, TargetType.valueOf(dimension.name()), sort);
    }

    public IssueRanking projectPresales(CurrentUser actor, ProjectDimension dimension, RankingSort sort) {
        return ranking(actor, Subject.PRESALES_SUPPORT, TargetType.valueOf(dimension.name()), sort);
    }

    public IssueRanking productPresales(CurrentUser actor, ProductDimension dimension, RankingSort sort) {
        return ranking(actor, Subject.PRESALES_SUPPORT, TargetType.valueOf(dimension.name()), sort);
    }

    public PresalesTrendAnalytics presalesTrends(CurrentUser actor, TrendGranularity volumeGranularity,
                                                 Integer volumeYear, TrendGranularity statusGranularity,
                                                 Integer statusYear) {
        var today = clock.businessDate();
        int year = today.getYear();
        int volumeEnd = volumeYear == null ? year : volumeYear;
        int statusEnd = statusYear == null ? year : statusYear;
        var volumePeriods = volumeGranularity.periods(volumeEnd);
        var statusPeriods = statusGranularity.periods(statusEnd);
        var rows = mapper.presalesCounts(actor, volumePeriods.getFirst().getYear() - 1, volumeEnd,
                statusPeriods.getFirst().getYear(), statusEnd);
        var years = new TreeSet<Integer>(Comparator.reverseOrder());
        years.addAll(mapper.presalesYears(actor));
        IntStream.rangeClosed(year - 4, year).forEach(years::add);
        var volume = volumeTrend(rows, volumeGranularity, volumeEnd, volumePeriods);
        var byStatus = Arrays.stream(TrendStatus.values())
                .map(status -> statusTrend(rows, statusGranularity, statusPeriods, status)).toList();
        return new PresalesTrendAnalytics(today, List.copyOf(years), volume, statusGranularity, statusEnd, byStatus);
    }

    private static VolumeTrend volumeTrend(List<MonthlyPresalesCount> rows, TrendGranularity granularity, int year,
                                           List<YearMonth> periods) {
        var points = periods.stream().map(period -> {
            var previous = period.minusYears(1);
            return new VolumeTrendPoint(granularity.period(period), granularity.label(period),
                    count(rows, granularity, period, null), granularity.period(previous),
                    count(rows, granularity, previous, null));
        }).toList();
        String currentLabel = granularity == TrendGranularity.MONTH ? year + "年" : "当年";
        String previousLabel = granularity == TrendGranularity.MONTH ? (year - 1) + "年" : "上年";
        return new VolumeTrend(granularity, year, currentLabel, previousLabel, points);
    }

    private static StatusTrendSeries statusTrend(List<MonthlyPresalesCount> rows, TrendGranularity granularity,
                                                List<YearMonth> periods, TrendStatus status) {
        var points = periods.stream().map(period -> new StatusTrendPoint(granularity.period(period),
                granularity.label(period), count(rows, granularity, period, status))).toList();
        int total = points.stream().mapToInt(StatusTrendPoint::count).sum();
        return new StatusTrendSeries(status.name(), status.label, total, points);
    }

    private static int count(List<MonthlyPresalesCount> rows, TrendGranularity granularity, YearMonth period,
                             TrendStatus status) {
        return rows.stream().filter(row -> status == null || row.status().equals(status.name()))
                .filter(row -> granularity == TrendGranularity.MONTH
                        ? row.period().equals(period) : row.period().getYear() == period.getYear())
                .mapToInt(MonthlyPresalesCount::count).sum();
    }

    private IssueRanking ranking(CurrentUser actor, Subject subject, TargetType type, RankingSort sort) {
        var today = clock.businessDate();
        var lastYearFrom = today.minusYears(1).plusDays(1);
        var last3MonthsFrom = today.minusMonths(3).plusDays(1);
        var items = mapper.rank(actor, subject, type, sort, today, lastYearFrom, last3MonthsFrom);
        return new IssueRanking(today, lastYearFrom, last3MonthsFrom, sort, items);
    }
}
