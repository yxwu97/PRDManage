package com.prdmanage.module.overview;

import static com.prdmanage.module.overview.OverviewTypes.*;
import static com.prdmanage.module.rd.RdTaskSql.*;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class RdTaskCockpitReader {
    private static final String METRIC_COUNTS = """
            COUNT(CASE WHEN %1$s THEN 1 END) overdue,
            COUNT(CASE WHEN %1$s AND DATEDIFF(:businessDate,t.planned_end_date)>:superOverdueDays THEN 1 END) super_overdue,
            COUNT(CASE WHEN t.status='COMPLETED' AND t.end_date BETWEEN :monthStart AND :businessDate THEN 1 END)
              month_completed,
            COUNT(CASE WHEN t.status='IN_PROGRESS' THEN 1 END) in_progress_count,
            COUNT(CASE WHEN %2$s THEN 1 END) uncompleted_count
            """.formatted(OVERDUE, UNCOMPLETED);
    private static final String DAILY_SCOPE = """
            , dates AS (
              SELECT CAST(:historyStart AS DATE) trend_date
              UNION ALL
              SELECT DATE_ADD(trend_date,INTERVAL 1 DAY) FROM dates WHERE trend_date<:businessDate
            ), overdue_history AS (
              SELECT t.id,d.trend_date
              FROM dates d JOIN scoped_rd_tasks t
                ON t.created_on<=d.trend_date AND t.planned_end_date<d.trend_date
                AND (%s OR t.end_date>d.trend_date)
            )
            """.formatted(UNCOMPLETED);
    private final JdbcClient jdbc;

    RdTaskCockpitReader(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    RdTaskOverdue current(OverviewQuery query, String scope) {
        return query.bind(jdbc, scope + "SELECT " + METRIC_COUNTS + " FROM scoped_rd_tasks t")
                .query(RdTaskOverdue.class).single();
    }

    List<RdTaskOwnerMetrics> byOwner(OverviewQuery query, String scope) {
        return query.bind(jdbc, scope + """
                SELECT p.user_id owner_id,COALESCE(u.display_name,'未分派') display_name,u.user_no,
                """ + METRIC_COUNTS + """
                FROM scoped_rd_tasks t
                LEFT JOIN t_rd_task_participant p ON p.task_id=t.id AND p.role='OWNER'
                LEFT JOIN t_user u ON u.id=p.user_id
                GROUP BY p.user_id,u.display_name,u.user_no
                HAVING uncompleted_count>0 OR month_completed>0
                ORDER BY p.user_id IS NULL,overdue DESC,uncompleted_count DESC,month_completed DESC,u.display_name,p.user_id
                """).query(RdTaskOwnerMetrics.class).list();
    }

    List<IssueOwnerOption> ownerOptions(OverviewQuery query, String scope, boolean includeInactive) {
        String status = includeInactive ? "" : "WHERE u.status='ACTIVE'";
        return query.bind(jdbc, scope + """
                SELECT DISTINCT u.id user_id,u.display_name,u.user_no,u.status
                FROM scoped_rd_tasks t JOIN t_rd_task_participant p ON p.task_id=t.id AND p.role='OWNER'
                JOIN t_user u ON u.id=p.user_id
                """ + status + " ORDER BY u.status,u.display_name,u.id").query(IssueOwnerOption.class).list();
    }

    int missingEndDateCount(OverviewQuery query, String scope, IssueMetricsFilter selection) {
        return query.bind(jdbc, scope + "SELECT COUNT(*) FROM scoped_rd_tasks t WHERE " + COMPLETED
                + " AND t.end_date IS NULL" + ownerFilter(selection, "t")).query(Integer.class).single();
    }

    Map<String, Map<LocalDate, Integer>> daily(OverviewQuery query, String scope, IssueMetricsFilter selection) {
        List<String> series = new ArrayList<>();
        if (selection.includeTotal()) {
            series.add(dailyGroup("TOTAL", ""));
        }
        if (selection.unassigned()) {
            series.add(dailyGroup("UNASSIGNED", " WHERE " + unassigned("h")));
        }
        if (!selection.ownerIds().isEmpty()) {
            series.add("""
                    SELECT CAST(p.user_id AS CHAR) series_key,h.trend_date,COUNT(*) overdue
                    FROM overdue_history h
                    JOIN t_rd_task_participant p ON p.task_id=h.id AND p.role='OWNER' AND p.user_id IN (:ownerIds)
                    GROUP BY p.user_id,h.trend_date
                    """);
        }
        return query.bind(jdbc, scope + DAILY_SCOPE + String.join("\nUNION ALL\n", series))
                .query(DailyCount.class).list().stream().collect(Collectors.groupingBy(DailyCount::seriesKey,
                        Collectors.toMap(DailyCount::trendDate, DailyCount::overdue)));
    }

    private static String dailyGroup(String key, String where) {
        return "SELECT '" + key + "' series_key,h.trend_date,COUNT(*) overdue FROM overdue_history h"
                + where + " GROUP BY h.trend_date";
    }

    static String ownerFilter(IssueMetricsFilter selection, String alias) {
        if (selection.includeTotal()) return "";
        if (selection.ownerIds().isEmpty()) return " AND " + unassigned(alias);
        String selected = "EXISTS (SELECT 1 FROM t_rd_task_participant p WHERE p.task_id=" + alias
                + ".id AND p.role='OWNER' AND p.user_id IN (:ownerIds))";
        return selection.unassigned() ? " AND (" + selected + " OR " + unassigned(alias) + ")" : " AND " + selected;
    }

    private static String unassigned(String alias) {
        return "NOT EXISTS (SELECT 1 FROM t_rd_task_participant p WHERE p.task_id=" + alias + ".id AND p.role='OWNER')";
    }

    record DailyCount(String seriesKey, LocalDate trendDate, int overdue) {}
}
