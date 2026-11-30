package com.prdmanage.module.overview;

import com.prdmanage.module.overview.OverviewTypes.IssueMonthly;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

@Component
class IssueMonthlyTrend {
    private final JdbcClient jdbc;

    IssueMonthlyTrend(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    List<IssueMonthly> load(OverviewQuery query, String scope, String relation, String owner, LocalDate date) {
        YearMonth base = YearMonth.from(date);
        YearMonth first = base.minusMonths(11);
        LocalDate previousThrough = date.minusYears(1);
        query.put("day", date).put("earliestMonth", first.minusYears(1).atDay(1))
                .put("previousThrough", previousThrough).put("previousNextMonth", base.minusYears(1).plusMonths(1).atDay(1));
        var counts = monthlyCounts(query, scope, relation, owner);
        return IntStream.range(0, 12).mapToObj(offset -> {
            YearMonth month = first.plusMonths(offset);
            LocalDate through = month.equals(base) ? date : month.atEndOfMonth();
            LocalDate previousEnd = month.equals(base) ? previousThrough : month.minusYears(1).atEndOfMonth();
            return point(month, through, previousEnd, counts);
        }).toList();
    }

    private Map<String, Integer> monthlyCounts(OverviewQuery query, String scope, String relation, String owner) {
        return query.bind(jdbc, "WITH " + scope + """
                SELECT DATE_FORMAT(i.proposed_on,'%Y-%m') month,COUNT(*) count
                """ + "FROM " + relation + " i\n" + """
                WHERE i.proposed_on BETWEEN :earliestMonth AND :day
                  AND NOT (i.proposed_on>:previousThrough AND i.proposed_on<:previousNextMonth)
                """ + owner + " GROUP BY month").query(MonthCount.class).list().stream()
                .collect(Collectors.toMap(MonthCount::month, MonthCount::count));
    }

    private static IssueMonthly point(YearMonth month, LocalDate through, LocalDate previousThrough,
                                      Map<String, Integer> counts) {
        String current = month.toString();
        String previous = month.minusYears(1).toString();
        return new IssueMonthly(current, counts.getOrDefault(current, 0), previous, counts.getOrDefault(previous, 0),
                through, previousThrough);
    }

    record MonthCount(String month, int count) {}
}
