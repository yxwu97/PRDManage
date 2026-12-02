package com.prdmanage.module.rd;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.contains;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.prdmanage.common.ApiErrors;
import com.prdmanage.common.ApiException;
import com.prdmanage.common.ApiExceptionHandler;
import com.prdmanage.common.BusinessClock;
import com.prdmanage.common.CurrentUser;
import com.prdmanage.common.RequestIds;
import com.prdmanage.module.access.ObjectAccessService;
import com.prdmanage.module.access.ObjectScopePolicy.SqlScope;
import com.prdmanage.module.access.TargetType;
import com.prdmanage.module.export.ExportRequest;
import java.lang.reflect.Proxy;
import java.sql.ResultSet;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcOperations;
import org.springframework.jdbc.core.namedparam.SqlParameterSource;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.method.annotation.AuthenticationPrincipalArgumentResolver;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.support.TransactionTemplate;

class RdTaskFilterExtensionTest {
    private static final CurrentUser ACTOR = new CurrentUser(100, "reader", "读者", false);
    private static final LocalDate TODAY = LocalDate.of(2026, 11, 30);
    private static final int SUPER_OVERDUE_DAYS = 9;
    private final ObjectMapper json = new ObjectMapper();
    private final List<Query> queries = new ArrayList<>();
    private MockMvc mvc;
    private RdTaskExportAdapter export;

    @BeforeEach
    void setUp() {
        var clock = new BusinessClock() {
            @Override public LocalDate businessDate() { return TODAY; }
        };
        var mapper = new RdTaskMapper(JdbcClient.create(jdbc()));
        var access = new ObjectAccessService(null, null, null) {
            @Override public SqlScope scope(CurrentUser actor, TargetType type, String alias) {
                assertThat(actor).isEqualTo(ACTOR);
                return switch (type) {
                    case RD_TASK -> new SqlScope(alias + ".id>=:visibleTask", Map.of("visibleTask", 101));
                    case RD_PROJECT -> new SqlScope(alias + ".id>=:visibleProject", Map.of("visibleProject", 201));
                    case ISSUE -> new SqlScope(alias + ".id>=:visibleIssue", Map.of("visibleIssue", 301));
                    default -> throw new AssertionError("Unexpected scope: " + type);
                };
            }
        };
        var service = new RdTaskService(mapper, null, null, access, null, null, null, null, clock,
                new TransactionTemplate(), null, null, null, SUPER_OVERDUE_DAYS);
        export = new RdTaskExportAdapter(mapper, access, clock, SUPER_OVERDUE_DAYS);
        mvc = MockMvcBuilders.standaloneSetup(new RdTaskController(service))
                .setCustomArgumentResolvers(new AuthenticationPrincipalArgumentResolver())
                .setControllerAdvice(new ApiExceptionHandler(new ApiErrors(json)))
                .addFilters(new RequestIds()).build();
        SecurityContextHolder.getContext().setAuthentication(
                UsernamePasswordAuthenticationToken.authenticated(ACTOR, null, List.of()));
    }

    @AfterEach
    void clearAuthentication() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void superOverdueFiltersOtherOwnersAndLoadsAllRolesInOneQuery() throws Exception {
        mvc.perform(get("/api/tasks").param("ownerId", "701").param("mine", "false").param("superOverdue", "true"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(2))
                .andExpect(jsonPath("$.data.items[0].ownerNames").value("责任人甲、责任人乙"))
                .andExpect(jsonPath("$.data.items[0].owners[*].displayName").value(contains("责任人甲", "责任人乙")))
                .andExpect(jsonPath("$.data.items[0].assistants[*].displayName").value(contains("协助人")))
                .andExpect(jsonPath("$.data.items[0].reviewers[*].displayName").value(contains("检查人")))
                .andExpect(jsonPath("$.data.items[0].sortOrder").value(1))
                .andExpect(jsonPath("$.data.items[0].predecessorTaskIds").value("0"))
                .andExpect(jsonPath("$.data.items[1].owners").isEmpty());
        assertThat(queries).hasSize(3);
        for (var query : List.of(queries.getFirst(), queries.getLast())) {
            assertThat(query.sql()).contains("tree.archived=0", "owner.role='OWNER'", "t.id>=:visibleTask",
                    "t.status IN ('NOT_STARTED','IN_PROGRESS','ON_HOLD') AND t.planned_end_date<:businessDate",
                    "DATEDIFF(:businessDate, t.planned_end_date)>:superOverdueDays").doesNotContain(":currentUser");
            assertThat(query.params().getValue("owner")).isEqualTo(701L);
            assertThat(query.params().getValue("businessDate")).isEqualTo(TODAY);
            assertThat(query.params().getValue("superOverdueDays")).isEqualTo(SUPER_OVERDUE_DAYS);
        }
        assertThat(queries.getFirst().sql()).contains("CASE WHEN (p.id>=:projFilter_visibleProject)",
                "CASE WHEN (issue.id>=:issueFilter_visibleIssue)", "ORDER BY t.update_time DESC, t.id DESC");
        assertThat(queries.getLast().sql()).doesNotContain(":projFilter_visibleProject", ":issueFilter_visibleIssue");
        var ownerQuery = queries.get(1);
        assertThat(ownerQuery.sql()).contains("relation.task_id IN (:ids)", "relation.role").doesNotContain("relation.role='OWNER'");
        assertThat(ownerQuery.params().getValue("ids")).isEqualTo(List.of(101L, 102L));
    }

    @Test
    void listAndExportUseTheSameInclusiveCompletionRangeWithoutImplicitMineFilter() throws Exception {
        mvc.perform(get("/api/tasks").param("completedFrom", "2026-11-01").param("completedTo", "2026-11-30"))
                .andExpect(status().isOk());
        var filters = json.readTree("""
                {"mine": false, "completedFrom": "2026-11-01", "completedTo": "2026-11-30"}
                """);
        export.fetch(ACTOR, new ExportRequest(filters, null, ExportRequest.Scope.CURRENT_PAGE,
                ExportRequest.Format.CSV, 1, 10), 0, 10);
        assertThat(queries).hasSize(5);
        for (var query : List.of(queries.getFirst(), queries.get(2), queries.get(3))) {
            assertThat(query.sql()).contains("t.status='COMPLETED'", RdTaskSql.COMPLETION_DATE + ">=:completedFrom",
                    RdTaskSql.COMPLETION_DATE + "<=:completedTo").doesNotContain(":currentUser");
            assertThat(query.params().getValue("completedFrom")).isEqualTo(LocalDate.of(2026, 11, 1));
            assertThat(query.params().getValue("completedTo")).isEqualTo(TODAY);
        }
    }

    @Test
    void explicitMineFilterStillMatchesAllParticipationRolesInListAndExport() throws Exception {
        mvc.perform(get("/api/tasks").param("mine", "true")).andExpect(status().isOk());
        var filters = json.readTree("{\"mine\":true}");
        export.fetch(ACTOR, new ExportRequest(filters, null, ExportRequest.Scope.CURRENT_PAGE,
                ExportRequest.Format.CSV, 1, 10), 0, 10);
        for (var query : List.of(queries.getFirst(), queries.get(2), queries.get(3))) {
            assertThat(query.sql()).contains("participant.user_id=:currentUser").doesNotContain("participant.role=");
            assertThat(query.params().getValue("currentUser")).isEqualTo(ACTOR.id());
        }
    }

    @Test
    void exportOverdueFlagsConstrainOnlyActiveTasks() throws Exception {
        var overdue = RdTaskFilter.fromExport(json.readTree("{\"overdue\":true}"));
        var superOverdue = RdTaskFilter.fromExport(json.readTree("{\"superOverdue\":true}"));
        var visible = new ObjectAccessService(null, null, null) {
            @Override public SqlScope scope(CurrentUser actor, TargetType type, String alias) {
                return new SqlScope("1=1", Map.of());
            }
        };
        assertThat(overdue.query(ACTOR, visible, TODAY, SUPER_OVERDUE_DAYS).whereSql())
                .contains("t.status IN ('NOT_STARTED','IN_PROGRESS','ON_HOLD') AND t.planned_end_date<:businessDate")
                .doesNotContain("DATEDIFF");
        assertThat(superOverdue.query(ACTOR, visible, TODAY, SUPER_OVERDUE_DAYS).whereSql())
                .contains("t.status IN ('NOT_STARTED','IN_PROGRESS','ON_HOLD') AND t.planned_end_date<:businessDate",
                        "DATEDIFF(:businessDate, t.planned_end_date)>:superOverdueDays");
    }

    @Test
    void pausedTaskFilterAndExportShareStateAndOrder() throws Exception {
        mvc.perform(get("/api/tasks").param("status", "ON_HOLD").param("sort", "sortOrder,ASC"))
                .andExpect(status().isOk());
        assertThat(queries.getFirst().params().getValue("statuses")).isEqualTo(List.of("ON_HOLD"));
        var filters = json.readTree("{\"status\":\"ON_HOLD\"}");
        var result = export.fetch(ACTOR, new ExportRequest(filters, null, ExportRequest.Scope.CURRENT_PAGE,
                ExportRequest.Format.CSV, 1, 10), 0, 10);
        assertThat(result.columns()).contains("顺序号", "前置任务", "协助人", "检查人");
        assertThat(result.rows().getFirst().get(7)).isEqualTo("已暂停");
        assertThat(queries.get(3).params().getValue("statuses")).isEqualTo(List.of("ON_HOLD"));
        assertThat(queries.get(3).sql()).contains("ORDER BY t.update_time DESC, t.id DESC");
    }

    @Test
    void invalidMultiStatusReturnsFieldValidationBeforeReadingTasks() throws Exception {
        mvc.perform(get("/api/tasks").param("status", "NOT_STARTED,UNKNOWN"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.data.fieldErrors.status").exists());
        assertThat(queries).isEmpty();
    }

    @Test
    void rejectsReversedRangeBeforeReadingAnyTasks() throws Exception {
        mvc.perform(get("/api/tasks").param("completedFrom", "2026-11-30").param("completedTo", "2026-11-01"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.data.fieldErrors.completedTo").exists());
        var filters = json.readTree("{\"completedFrom\":\"2026-11-30\",\"completedTo\":\"2026-11-01\"}");
        assertThatThrownBy(() -> RdTaskFilter.fromExport(filters)).isInstanceOf(ApiException.class);
        assertThat(queries).isEmpty();
    }

    private NamedParameterJdbcOperations jdbc() {
        return (NamedParameterJdbcOperations) Proxy.newProxyInstance(getClass().getClassLoader(),
                new Class<?>[]{NamedParameterJdbcOperations.class}, (proxy, method, args) -> {
                    if (method.getName().equals("getJdbcOperations")) return null;
                    if (!method.getName().equals("query") || !(args[2] instanceof RowMapper<?> mapper)) {
                        throw new AssertionError("Unexpected JDBC method: " + method.getName());
                    }
                    String sql = (String) args[0];
                    queries.add(new Query(sql, (SqlParameterSource) args[1]));
                    if (sql.contains("SELECT COUNT(*)")) return List.of(2);
                    if (sql.contains("relation.task_id IN (:ids)")) {
                        return List.of(mapper.mapRow(person(701, "OWNER", "责任人甲"), 0),
                                mapper.mapRow(person(702, "OWNER", "责任人乙"), 1),
                                mapper.mapRow(person(703, "ASSISTANT", "协助人"), 2),
                                mapper.mapRow(person(704, "REVIEWER", "检查人"), 3));
                    }
                    return List.of(mapper.mapRow(task(101, "责任人甲、责任人乙"), 0),
                            mapper.mapRow(task(102, ""), 1));
                });
    }

    private static ResultSet person(long id, String role, String name) {
        return row(Map.of("task_id", 101L, "user_id", id, "display_name", name, "role", role));
    }

    private static ResultSet task(long id, String ownerNames) {
        return row(Map.of("id", id, "project_id", 201L, "task_no", "TASK-" + id,
                "status", "ON_HOLD", "owner_names", ownerNames, "sort_order", (int) (id - 100),
                "predecessor_task_ids", "0"));
    }

    private static ResultSet row(Map<String, ?> columns) {
        return (ResultSet) Proxy.newProxyInstance(RdTaskFilterExtensionTest.class.getClassLoader(),
                new Class<?>[]{ResultSet.class}, (proxy, method, args) -> {
                    Object value = columns.get(args[0]);
                    return switch (method.getName()) {
                        case "getLong" -> value == null ? 0L : value;
                        case "getBoolean" -> value != null && (boolean) value;
                        default -> value;
                    };
                });
    }

    private record Query(String sql, SqlParameterSource params) {
    }
}
