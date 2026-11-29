package com.prdmanage.module.overview;

import com.prdmanage.module.overview.OverviewTypes.IssueMonthly;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.springframework.stereotype.Component;

@Component
class IssueMonthlyTrend {
    private final IssueCockpitReader reader;

    IssueMonthlyTrend(IssueCockpitReader reader) {
        this.reader = reader;
    }

    List<IssueMonthly> load(OverviewQuery query, String scope, String owner, LocalDate date) {
        YearMonth base = YearMonth.from(date);
        YearMonth first = base.minusMonths(11);
        LocalDate previousThrough = date.minusYears(1);
        query.put("day", date).put("earliestMonth", first.minusYears(1).atDay(1))
                .put("previousThrough", previousThrough).put("previousNextMonth", base.minusYears(1).plusMonths(1).atDay(1));
        var counts = reader.monthly(query, scope, owner).stream().collect(Collectors.toMap(
                IssueCockpitReader.MonthCount::month, IssueCockpitReader.MonthCount::count));
        return IntStream.range(0, 12).mapToObj(offset -> {
            YearMonth month = first.plusMonths(offset);
            LocalDate through = month.equals(base) ? date : month.atEndOfMonth();
            LocalDate previousEnd = month.equals(base) ? previousThrough : month.minusYears(1).atEndOfMonth();
            return point(month, through, previousEnd, counts);
        }).toList();
    }

    private static IssueMonthly point(YearMonth month, LocalDate through, LocalDate previousThrough,
                                      Map<String, Integer> counts) {
        String current = month.toString();
        String previous = month.minusYears(1).toString();
        return new IssueMonthly(current, counts.getOrDefault(current, 0), previous, counts.getOrDefault(previous, 0),
                through, previousThrough);
    }
}
