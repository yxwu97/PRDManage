package com.prdmanage.module.overview;

import static com.prdmanage.module.overview.OverviewTypes.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.prdmanage.common.ApiException;
import com.prdmanage.common.BusinessClock;
import com.prdmanage.common.CurrentUser;
import com.prdmanage.module.access.ObjectAccessAdapter.Target;
import com.prdmanage.module.access.ObjectAccessService;
import com.prdmanage.module.access.ObjectKey;
import com.prdmanage.module.access.ObjectScopePolicy.SqlScope;
import com.prdmanage.module.access.TargetType;
import com.prdmanage.module.system.permission.PermissionService;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;

class OverviewProgressUnitTest {
    private static final CurrentUser ACTOR = new CurrentUser(42L, "O-42", "验收人员", false);
    private static final LocalDate DAY = LocalDate.of(2026, 12, 10);
    private static final IssueMetricsQuery TOTAL = new IssueMetricsQuery(null, null, null, null, null, null, null);

    private final ObjectAccessService access = mock(ObjectAccessService.class);
    private final BusinessClock clock = mock(BusinessClock.class);
    private final PermissionService permissions = mock(PermissionService.class);
    private final RdTaskCockpitReader rdCockpit = mock(RdTaskCockpitReader.class);
    private final IssueCockpitReader owners = mock(IssueCockpitReader.class);
    private final IssueMonthlyTrend monthly = mock(IssueMonthlyTrend.class);

    @Test
    void rejectsRequestsMissingTheBusinessModuleViewPermission() {
        var presales = new WorkbenchPresalesService(access, clock, null, null, monthly, permissions);
        var issues = new WorkbenchIssueService(access, clock, null, monthly, permissions);
        var rd = new WorkbenchRdService(access, clock, null, null, monthly, permissions);
        when(permissions.hasAction(ACTOR, "RD_PROJECT", "VIEW")).thenReturn(true);
        when(permissions.hasAction(ACTOR, "COCKPIT", "VIEW")).thenReturn(true);

        assertForbidden(() -> presales.load(ACTOR, new WorkbenchPresalesQuery(null, null, null)));
        assertForbidden(() -> issues.load(ACTOR, new WorkbenchIssueQuery(null, null, null)));
        assertForbidden(() -> rd.load(ACTOR, new WorkbenchRdQuery(null, null, null)));
        assertForbidden(() -> cockpit().load(ACTOR, TOTAL));
        verifyNoInteractions(access, rdCockpit);
    }

    @Test
    void verifiesSelectedIntegrationProjectAndExcludesAllRdProjects() {
        when(permissions.hasAction(ACTOR, "COCKPIT", "VIEW")).thenReturn(true);
        when(permissions.hasAction(ACTOR, "RD_TASK", "VIEW")).thenReturn(true);
        when(access.requireReadable(ACTOR, new ObjectKey(TargetType.INTEGRATION_PROJECT, 12L)))
                .thenReturn(new Target("集成项目", false));
        when(access.scope(eq(ACTOR), any(TargetType.class), anyString())).thenReturn(new SqlScope("1=1", Map.of()));
        when(clock.now()).thenReturn(Instant.parse("2026-12-09T16:05:00Z"));
        when(rdCockpit.current(any(), anyString())).thenReturn(new RdTaskOverdue(0, 0, 0, 0, 0));

        var data = cockpit().load(ACTOR, new IssueMetricsQuery(
                "INTEGRATION_PROJECT", "12", null, null, null, null, null));
        var sql = ArgumentCaptor.forClass(String.class);
        verify(rdCockpit).current(any(), sql.capture());
        assertThat(sql.getValue()).contains("SELECT * FROM visible_rd_projects p WHERE p.archived=0 AND 1=0",
                "FROM t_rd_task t JOIN rd_projects p ON p.id=t.project_id");
        assertThat(data).extracting(RdTaskMetrics::overdue, RdTaskMetrics::superOverdue, RdTaskMetrics::monthCompleted,
                RdTaskMetrics::inProgressCount, RdTaskMetrics::uncompletedCount, RdTaskMetrics::missingEndDateCount)
                .containsOnly(0);
        assertThat(data.daily()).hasSize(30).allMatch(point -> point.overdue() == 0);
        assertThat(data.daily().getLast().date()).isEqualTo(DAY);
    }

    @Test
    void historyUsesAuditedTransitionsAndCountsMissingTerminalDatesSeparately() {
        when(access.scope(eq(ACTOR), any(TargetType.class), anyString())).thenReturn(new SqlScope("1=1", Map.of()));
        var query = new OverviewQuery(access, ACTOR);
        String scope = CockpitSql.rdTaskScope(query, null);
        assertThat(scope).contains(
                "CASE WHEN t.status='COMPLETED' THEN COALESCE(t.actual_end_date,",
                "WHEN t.status='CANCELLED' THEN COALESCE(DATE(CONVERT_TZ",
                "MAX(audit_log.create_time)", "audit_log.target_type='RD_TASK'",
                "audit_log.target_id=t.id", "audit_log.action='COMPLETE'",
                "audit_log.action='CANCEL'", "'+00:00','+08:00')),t.actual_end_date) END end_date");

        JdbcClient jdbc = mock(JdbcClient.class, RETURNS_DEEP_STUBS);
        when(jdbc.sql(contains("t.end_date IS NULL")).params(anyMap()).query(Integer.class).single()).thenReturn(2);
        when(jdbc.sql(contains("overdue_history AS")).params(anyMap()).query(RdTaskCockpitReader.DailyCount.class).list())
                .thenReturn(List.of());
        var reader = new RdTaskCockpitReader(jdbc);
        var selection = IssueMetricsFilter.parse(TOTAL);
        assertThat(reader.daily(query, scope, selection)).isEmpty();
        assertThat(reader.missingEndDateCount(query, scope, selection)).isEqualTo(2);

        var sql = ArgumentCaptor.forClass(String.class);
        verify(jdbc, atLeastOnce()).sql(sql.capture());
        assertThat(sql.getAllValues()).anySatisfy(statement -> assertThat(statement).contains(
                "t.created_on<=d.trend_date AND t.planned_end_date<d.trend_date",
                "AND (t.status IN ('NOT_STARTED','IN_PROGRESS','ON_HOLD') OR t.end_date>d.trend_date)"));
        assertThat(sql.getAllValues()).anySatisfy(statement -> assertThat(statement).contains(
                "t.status IN ('COMPLETED','CANCELLED') AND t.end_date IS NULL"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void monthlyRdTrendUsesTheBusinessCreationDayAndSameDayPriorYear() {
        JdbcClient jdbc = mock(JdbcClient.class);
        JdbcClient.StatementSpec statement = mock(JdbcClient.StatementSpec.class);
        JdbcClient.MappedQuerySpec<IssueMonthlyTrend.MonthCount> rows = mock(JdbcClient.MappedQuerySpec.class);
        when(jdbc.sql(anyString())).thenReturn(statement);
        when(statement.params(anyMap())).thenReturn(statement);
        when(statement.query(IssueMonthlyTrend.MonthCount.class)).thenReturn(rows);
        when(rows.list()).thenReturn(List.of(new IssueMonthlyTrend.MonthCount("2026-12", 3),
                new IssueMonthlyTrend.MonthCount("2025-12", 2)));

        var query = new OverviewQuery(access, ACTOR);
        var values = new IssueMonthlyTrend(jdbc).load(query, "WITH RECURSIVE scoped_rd_tasks AS (SELECT 1)\n",
                "scoped_rd_tasks", "created_on", "", DAY);
        assertThat(values).hasSize(12);
        assertThat(values.getLast()).isEqualTo(new IssueMonthly("2026-12", 3, "2025-12", 2, DAY, DAY.minusYears(1)));
        verify(jdbc).sql(contains("NOT (i.created_on>:previousThrough AND i.created_on<:previousNextMonth)"));
        verify(statement).params(argThat((Map<String, ?> parameters) ->
                DAY.minusYears(1).equals(parameters.get("previousThrough"))));
    }

    private RdTaskCockpitService cockpit() {
        return new RdTaskCockpitService(access, clock, rdCockpit, owners, monthly, permissions, 7);
    }

    private static void assertForbidden(Runnable action) {
        assertThatThrownBy(action::run).isInstanceOfSatisfying(ApiException.class, exception -> {
            assertThat(exception.status()).isEqualTo(HttpStatus.FORBIDDEN);
            assertThat(exception.errorCode()).isEqualTo("OPERATION_FORBIDDEN");
        });
    }
}
