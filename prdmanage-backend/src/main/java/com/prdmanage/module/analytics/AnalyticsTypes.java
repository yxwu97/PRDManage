package com.prdmanage.module.analytics;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.stream.IntStream;

final class AnalyticsTypes {
    private AnalyticsTypes() {
    }

    enum ProjectDimension { INTEGRATION_PROJECT, RD_PROJECT }

    enum ProductDimension { HARDWARE_PRODUCT, SOFTWARE_PRODUCT, DEVICE_MODEL }

    enum RankingSort {
        TOTAL("total_count", "total_count DESC,last_year_count DESC,last_3_months_count DESC"),
        LAST_YEAR("last_year_count", "last_year_count DESC,total_count DESC,last_3_months_count DESC"),
        LAST_3_MONTHS("last_3_months_count", "last_3_months_count DESC,total_count DESC,last_year_count DESC");

        final String column;
        final String order;

        RankingSort(String column, String order) {
            this.column = column;
            this.order = order;
        }
    }

    record RankingRow(long targetId, String targetNo, String targetName, String secondaryLabel,
                      boolean archivedOrDisabled, int totalCount, int lastYearCount, int last3MonthsCount) {
    }

    record IssueRanking(LocalDate businessDate, LocalDate lastYearFrom, LocalDate last3MonthsFrom,
                        RankingSort sortBy, List<RankingRow> items) {
    }

    enum TrendGranularity {
        MONTH, YEAR;

        List<YearMonth> periods(int year) {
            return this == MONTH
                    ? IntStream.rangeClosed(1, 12).mapToObj(month -> YearMonth.of(year, month)).toList()
                    : IntStream.rangeClosed(year - 4, year).mapToObj(value -> YearMonth.of(value, 1)).toList();
        }

        String period(YearMonth value) {
            return this == MONTH ? value.toString() : Integer.toString(value.getYear());
        }

        String label(YearMonth value) {
            return this == MONTH ? value.getMonthValue() + "月" : value.getYear() + "年";
        }
    }

    enum TrendStatus {
        UNASSIGNED("未分派"), IN_PROGRESS("处理中"), RESOLVED("已解决"), CLOSED("已关闭");

        final String label;

        TrendStatus(String label) {
            this.label = label;
        }
    }

    record VolumeTrendPoint(String period, String axisLabel, int currentCount, String previousPeriod,
                            int previousCount) {
    }

    record VolumeTrend(TrendGranularity granularity, int year, String currentLabel, String previousLabel,
                       List<VolumeTrendPoint> points) {
    }

    record StatusTrendPoint(String period, String axisLabel, int count) {
    }

    record StatusTrendSeries(String status, String label, int total, List<StatusTrendPoint> points) {
    }

    record PresalesTrendAnalytics(LocalDate businessDate, List<Integer> availableYears, VolumeTrend volume,
                                  TrendGranularity statusGranularity, int statusYear,
                                  List<StatusTrendSeries> byStatus) {
    }

    record MonthlyPresalesCount(YearMonth period, String status, int count) {
    }
}
