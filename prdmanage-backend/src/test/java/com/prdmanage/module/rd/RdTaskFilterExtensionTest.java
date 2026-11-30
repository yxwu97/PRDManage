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
                    default -> throw new AssertionError("Unexpected scope: " + type);
                };
            }
        };
        var service = new RdTaskService(mapper, null, null, access, null, null, null, null, clock,
                new TransactionTemplate(), SUPER_OVERDUE_DAYS);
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
    void superOverdueFiltersOtherOwnersAndLoadsOwnersInOneQuery() throws Exception {
        mvc.perform(get("/api/tasks").param("ownerId", "701").param("mine", "false").param("superOverdue", "true"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(2))
                .andExpect(jsonPath("$.data.items[0].ownerNames").value("责任人甲、责任人乙"))
                .andExpect(jsonPath("$.data.items[0].owners[*].displayName").value(contains("责任人甲", "责任人乙")))
                .andExpect(jsonPath("$.data.items[1].owners").isEmpty());
        assertThat(queries).hasSize(3);
        for (var query : List.of(queries.getFirst(), queries.getLast())) {
            assertThat(query.sql()).contains("tree.archived=0", "owner.role='OWNER'", "t.id>=:visibleTask",
                    "p.id>=:visibleProject", "t.status IN ('NOT_STARTED','IN_PROGRESS') AND t.planned_end_date<:businessDate",
                    "DATEDIFF(:businessDate, t.planned_end_date)>:superOverdueDays").doesNotContain(":currentUser");
            assertThat(query.params().getValue("owner")).isEqualTo(701L);
            assertThat(query.params().getValue("businessDate")).isEqualTo(TODAY);
            assertThat(query.params().getValue("superOverdueDays")).isEqualTo(SUPER_OVERDUE_DAYS);
        }
        var ownerQuery = queries.get(1);
        assertThat(ownerQuery.sql()).contains("relation.task_id IN (:ids)", "relation.role='OWNER'");
        assertThat(ownerQuery.params().getValue("ids")).isEqualTo(List.of(101L, 102L));
    }

    @Test
    void listAndExportUseTheSameInclusiveCompletionRangeAndMineRemainsTrueForExport() throws Exception {
        mvc.perform(get("/api/tasks").param("completedFrom", "2026-11-01").param("completedTo", "2026-11-30"))
                .andExpect(status().isOk());
        var filters = json.readTree("""
                {"mine": false, "completedFrom": "2026-11-01", "completedTo": "2026-11-30"}
                """);
        export.fetch(ACTOR, new ExportRequest(filters, null, ExportRequest.Scope.CURRENT_PAGE,
                ExportRequest.Format.CSV, 1, 10), 0, 10);
        assertThat(queries).hasSize(4);
        for (var query : List.of(queries.getFirst(), queries.get(2), queries.getLast())) {
            assertThat(query.sql()).contains("t.status='COMPLETED'", "t.actual_end_date>=:completedFrom",
                    "t.actual_end_date<=:completedTo", "participant.user_id=:currentUser");
            assertThat(query.params().getValue("completedFrom")).isEqualTo(LocalDate.of(2026, 11, 1));
            assertThat(query.params().getValue("completedTo")).isEqualTo(TODAY);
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
                .contains("t.status IN ('NOT_STARTED','IN_PROGRESS') AND t.planned_end_date<:businessDate")
                .doesNotContain("DATEDIFF");
        assertThat(superOverdue.query(ACTOR, visible, TODAY, SUPER_OVERDUE_DAYS).whereSql())
                .contains("t.status IN ('NOT_STARTED','IN_PROGRESS') AND t.planned_end_date<:businessDate",
                        "DATEDIFF(:businessDate, t.planned_end_date)>:superOverdueDays");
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
                        return List.of(mapper.mapRow(row(Map.of("task_id", 101L, "user_id", 701L,
                                        "display_name", "责任人甲")), 0),
                                mapper.mapRow(row(Map.of("task_id", 101L, "user_id", 702L,
                                        "display_name", "责任人乙")), 1));
                    }
                    return List.of(mapper.mapRow(task(101, "责任人甲、责任人乙"), 0),
                            mapper.mapRow(task(102, ""), 1));
                });
    }

    private static ResultSet task(long id, String ownerNames) {
        return row(Map.of("id", id, "project_id", 201L, "task_no", "TASK-" + id,
                "status", "IN_PROGRESS", "owner_names", ownerNames));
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
