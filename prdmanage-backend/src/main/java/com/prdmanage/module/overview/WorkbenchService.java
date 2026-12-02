package com.prdmanage.module.overview;

import static com.prdmanage.module.overview.OverviewTypes.*;

import com.prdmanage.common.BusinessClock;
import com.prdmanage.common.CurrentUser;
import com.prdmanage.common.PageResult;
import com.prdmanage.module.access.ObjectAccessService;
import com.prdmanage.module.access.TargetType;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
class WorkbenchService {
    private static final String ORDER = " ORDER BY due_date IS NULL,due_date,target_type,target_id";
    private static final String DUE_7 = "due_date BETWEEN :day AND :day7";
    private static final String DATE_RANGE = "due_date<=:day7";
    private final JdbcClient jdbc;
    private final ObjectAccessService access;
    private final BusinessClock clock;

    WorkbenchService(JdbcClient jdbc, ObjectAccessService access, BusinessClock clock) {
        this.jdbc = jdbc;
        this.access = access;
        this.clock = clock;
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Workbench load(CurrentUser user, WorkQuery query) {
        var page = OverviewQuery.page(query.pageNum(), query.pageSize());
        var asOf = clock.now();
        var day = LocalDate.ofInstant(asOf, BusinessClock.BUSINESS_ZONE);
        var statement = new OverviewQuery(access, user).put("userId", user.id()).put("day", day)
                .put("day7", day.plusDays(7)).put("limit", page.size()).put("offset", page.offset());
        String scope = todoSql(statement, query.source());
        var counts = statement.bind(jdbc, scope + """
                SELECT COUNT(*) AS `all`, COALESCE(SUM(handle),0) AS handle, COALESCE(SUM(review),0) AS review,
                  COALESCE(SUM(verify_close),0) AS verify_close, COALESCE(SUM(due_date<:day),0) AS overdue,
                  COALESCE(SUM(due_date BETWEEN :day AND :day7),0) AS due_in7
                FROM todos
                """).query(WorkCounts.class).single();
        String filter = " WHERE " + duty(query.duty()) + " AND " + due(query.due());
        int total = statement.bind(jdbc, scope + "SELECT COUNT(*) FROM todos" + filter).query(Integer.class).single();
        var items = statement.bind(jdbc, scope + "SELECT * FROM todos" + filter + ORDER + " LIMIT :limit OFFSET :offset")
                .query(TodoRow.class).list().stream().map(row -> normalize(row, day)).toList();
        var reminders = statement.bind(jdbc, scope + "SELECT * FROM todos WHERE " + DATE_RANGE + ORDER + " LIMIT 5")
                .query(TodoRow.class).list().stream().map(row -> normalize(row, day)).toList();
        return new Workbench(asOf, day, SOURCES, counts, new PageResult<>(items, total, page.num(), page.size()),
                new Reminders(reminders, counts.overdue() + counts.dueIn7()));
    }

    private static String todoSql(OverviewQuery query, Source source) {
        String base = query.projects(null);
        var branches = new ArrayList<String>();
        if (source == null || source == Source.ALL || source == Source.RD_TASK) branches.add(rdTodos(query));
        if (source == null || source == Source.ALL || source == Source.INTEGRATION_TASK) branches.add(integrationTodos(query));
        if (source != Source.RD_TASK && source != Source.INTEGRATION_TASK) branches.add(issueTodos(query, source));
        return base + ", todos AS (" + String.join(" UNION ALL ", branches) + ") ";
    }

    private static String rdTodos(OverviewQuery query) {
        return """
                SELECT 'RD_TASK' target_type,t.id target_id,'RD_TASK' source,t.task_no code,t.name title,
                  'RD_PROJECT' project_type,p.id project_id,p.name project_name,
                  MAX(m.role='OWNER') handle,MAX(m.role='REVIEWER') review,0 verify_close,t.status,t.planned_end_date due_date
                FROM t_rd_task_participant m JOIN t_rd_task t ON t.id=m.task_id JOIN rd_projects p ON p.id=t.project_id
                WHERE m.user_id=:userId AND m.role IN ('OWNER','REVIEWER')
                  AND t.status IN ('NOT_STARTED','IN_PROGRESS','ON_HOLD')
                  AND %s GROUP BY t.id,p.id,p.name
                """.formatted(query.scope(TargetType.RD_TASK, "t"));
    }

    private static String integrationTodos(OverviewQuery query) {
        return """
                SELECT 'INTEGRATION_TASK' target_type,t.id target_id,'INTEGRATION_TASK' source,t.task_no code,t.name title,
                  'INTEGRATION_PROJECT' project_type,p.id project_id,p.name project_name,
                  1 handle,0 review,0 verify_close,t.status,t.planned_end_date due_date
                FROM t_integration_task t JOIN integration_projects p ON p.id=t.project_id
                WHERE t.owner_id=:userId AND t.status IN ('NOT_STARTED','IN_PROGRESS') AND %s
                """.formatted(query.scope(TargetType.INTEGRATION_TASK, "t"));
    }

    private static String issueTodos(OverviewQuery query, Source source) {
        String fromIssues = """
                SELECT 'ISSUE' target_type,i.id target_id,i.type source,i.issue_no code,i.title,
                  CASE WHEN rd.id IS NOT NULL THEN 'RD_PROJECT'
                    WHEN ip.id IS NOT NULL THEN 'INTEGRATION_PROJECT' END project_type,
                  COALESCE(rd.id,ip.id) project_id,COALESCE(rd.name,ip.name) project_name,
                  (i.status='IN_PROGRESS') handle,0 review,
                  (i.status='RESOLVED') verify_close,i.status,NULL due_date
                FROM t_issue i
                LEFT JOIN visible_rd_projects rd ON rd.id=i.rd_project_id
                LEFT JOIN visible_integration_projects ip ON ip.id=i.integration_project_id
                WHERE ((i.status='IN_PROGRESS' AND EXISTS (
                  SELECT 1 FROM t_issue_participant m WHERE m.issue_id=i.id AND m.user_id=:userId AND m.role='OWNER'))
                  OR (i.status='RESOLVED' AND i.proposed_by=:userId)) AND %s
                """.formatted(query.scope(TargetType.ISSUE, "i"));
        if (source == Source.REQUIREMENT || source == Source.BUG) {
            query.put("source", source.name());
            fromIssues += " AND i.type=:source";
        }
        return fromIssues;
    }

    private static String duty(Duty duty) {
        return switch (duty == null ? Duty.ALL : duty) {
            case ALL -> "1=1";
            case HANDLE -> "handle=1";
            case REVIEW -> "review=1";
            case VERIFY_CLOSE -> "verify_close=1";
        };
    }

    private static String due(Due due) {
        return switch (due == null ? Due.ALL : due) {
            case ALL -> "1=1";
            case OVERDUE -> "due_date<:day";
            case DUE_7 -> DUE_7;
            case OVERDUE_OR_DUE_7 -> DATE_RANGE;
        };
    }

    private static Todo normalize(TodoRow row, LocalDate day) {
        var duties = new ArrayList<String>();
        if (row.handle()) duties.add("HANDLE");
        if (row.review()) duties.add("REVIEW");
        if (row.verifyClose()) duties.add("VERIFY_CLOSE");
        LocalDate due = row.dueDate();
        boolean overdue = due != null && due.isBefore(day);
        String state = due == null ? "NO_DUE_DATE" : overdue ? "OVERDUE" :
                due.isAfter(day.plusDays(7)) ? "NORMAL" : "DUE_7";
        Integer overdueDays = overdue ? Math.toIntExact(ChronoUnit.DAYS.between(due, day)) : null;
        ProjectKey project = row.projectId() == null ? null : new ProjectKey(row.projectType(), row.projectId());
        return new Todo(row.targetType(), row.targetId(), row.source(), row.code(), row.title(), project,
                row.projectName(), duties, row.status(), due, state, overdueDays);
    }
}
