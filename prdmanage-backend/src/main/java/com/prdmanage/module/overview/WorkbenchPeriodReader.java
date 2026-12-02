package com.prdmanage.module.overview;

import static com.prdmanage.module.overview.OverviewTypes.*;

import java.time.LocalDate;
import java.util.List;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class WorkbenchPeriodReader {
    private final JdbcClient jdbc;

    WorkbenchPeriodReader(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    IssuePeriods load(OverviewQuery query, String scope, Source source, LocalDate day) {
        query.put("day", day).put("monthStart", day.withDayOfMonth(1)).put("yearStart", day.withDayOfYear(1));
        var rows = query.bind(jdbc, scope + """
                , period_work AS (
                  SELECT id,status,%s work_date FROM %s WHERE %s BETWEEN :yearStart AND :day
                )
                SELECT p.user_id,COALESCE(u.display_name,'未分派') display_name,u.user_no,
                  COUNT(CASE WHEN i.work_date>=:monthStart AND %s THEN 1 END) month_done,
                  COUNT(CASE WHEN i.work_date>=:monthStart AND %s THEN 1 END) month_open,
                  COUNT(CASE WHEN %s THEN 1 END) year_done,
                  COUNT(CASE WHEN %s THEN 1 END) year_open,
                  (SELECT COUNT(*) FROM period_work WHERE work_date>=:monthStart) month_total,
                  (SELECT COUNT(*) FROM period_work) year_total
                FROM period_work i
                LEFT JOIN %s p ON p.%s=i.id AND p.role='OWNER'
                LEFT JOIN t_user u ON u.id=p.user_id
                GROUP BY p.user_id,u.display_name,u.user_no
                ORDER BY p.user_id IS NULL,p.user_id
                """.formatted(source.dateColumn, source.relation, source.dateColumn,
                        source.completed, source.incomplete, source.completed, source.incomplete,
                        source.participants, source.foreignKey)).query(OwnerPeriods.class).list();
        return periods(rows);
    }

    private static IssuePeriods periods(List<OwnerPeriods> rows) {
        int monthTotal = rows.isEmpty() ? 0 : rows.getFirst().monthTotal();
        int yearTotal = rows.isEmpty() ? 0 : rows.getFirst().yearTotal();
        return new IssuePeriods(
                new IssuePeriod(monthTotal, rows.stream().filter(row -> row.monthDone() + row.monthOpen() > 0)
                        .map(OwnerPeriods::month).toList()),
                new IssuePeriod(yearTotal, rows.stream().map(OwnerPeriods::year).toList()));
    }

    enum Source {
        PRESALES("scoped_presales", "proposed_on", "t_presales_support_participant", "support_id",
                "i.status IN ('RESOLVED','CLOSED')", "i.status IN ('UNASSIGNED','IN_PROGRESS')"),
        RD_TASK("scoped_rd_tasks", "created_on", "t_rd_task_participant", "task_id",
                "i.status IN ('COMPLETED','CANCELLED')", "i.status IN ('NOT_STARTED','IN_PROGRESS','ON_HOLD')");

        final String relation;
        final String dateColumn;
        final String participants;
        final String foreignKey;
        final String completed;
        final String incomplete;

        Source(String relation, String dateColumn, String participants, String foreignKey,
               String completed, String incomplete) {
            this.relation = relation;
            this.dateColumn = dateColumn;
            this.participants = participants;
            this.foreignKey = foreignKey;
            this.completed = completed;
            this.incomplete = incomplete;
        }
    }

    record OwnerPeriods(Long userId, String displayName, String userNo, int monthDone, int monthOpen,
                        int yearDone, int yearOpen, int monthTotal, int yearTotal) {
        PeriodIssueOwner month() {
            return new PeriodIssueOwner(userId, displayName, userNo, monthDone, monthOpen);
        }

        PeriodIssueOwner year() {
            return new PeriodIssueOwner(userId, displayName, userNo, yearDone, yearOpen);
        }
    }
}
