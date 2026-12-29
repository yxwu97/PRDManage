package com.prdmanage.module.overview;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.prdmanage.common.CurrentUser;
import com.prdmanage.module.access.ObjectAccessService;
import java.io.IOException;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.StreamSupport;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

@EnabledIfEnvironmentVariable(named = "PRD_COCKPIT_IT", matches = "true")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@Import(IssueCockpitIntegrationTest.ClockConfiguration.class)
@DirtiesContext
class PresalesCockpitIntegrationTest {
    private static final LocalDate DAY = LocalDate.of(2028, 2, 29);
    private static final long ADMIN = 992211;
    private static final long READER = 992212;
    private static final long RETIRED = 992213;
    private static final long RD = 992221;
    private static final long INTEGRATION = 992222;
    private static final long EMPTY_RD = 992223;
    private static final String OPEN = "&status=UNASSIGNED,IN_PROGRESS,RESOLVED";

    @Autowired JdbcClient jdbc;
    @Autowired TestRestTemplate http;
    @Autowired ObjectAccessService access;

    private final String password = UUID.randomUUID().toString();
    private String admin;
    private String reader;
    private boolean fixtureCreated;

    @DynamicPropertySource
    static void isolation(DynamicPropertyRegistry registry) throws IOException {
        IssueCockpitIntegrationTest.isolation(registry);
    }

    @BeforeAll
    void prepare() {
        assertThat(jdbc.sql("SELECT DATABASE()").query(String.class).single()).isEqualTo("prdmanage_cockpit_it");
        assertThat(jdbc.sql("SELECT COUNT(*) FROM t_presales_support").query(Integer.class).single()).isZero();
        fixtureCreated = true;
        var hash = new BCryptPasswordEncoder().encode(password);
        user(ADMIN, "PS-ADMIN", "售前验收管理员", "ACTIVE", hash, true);
        user(READER, "PS-READER", "售前验收工程师", "ACTIVE", hash, false);
        user(RETIRED, "PS-RETIRED", "售前验收已离职", "DISABLED", null, false);
        projects();
        supports();
        admin = login("PS-ADMIN");
        reader = login("PS-READER");
    }

    @Test
    void reportsOverviewAndMetricsForBothProjectTypesAndEnforcesAdminAccess() {
        var overview = get("overview", "", admin, 200).path("metrics").path("presalesSupports");
        assertCount(overview, 8, 4);
        assertThat(overview.size()).isEqualTo(2);
        assertSummary(get("presales-metrics", "", admin, 200), 8, 4, 5, 3);
        String rd = "?projectType=RD_PROJECT&projectId=" + RD;
        String integration = "?projectType=INTEGRATION_PROJECT&projectId=" + INTEGRATION;
        for (String scope : List.of(rd, integration)) {
            assertCount(get("overview", scope, admin, 200).path("metrics").path("presalesSupports"), 3, 2);
        }
        assertSummary(get("presales-metrics", rd, admin, 200), 3, 2, 3, 2);
        assertSummary(get("presales-metrics", integration, admin, 200), 3, 2, 2, 1);
        var empty = get("presales-metrics", "?projectType=RD_PROJECT&projectId=" + EMPTY_RD, admin, 200);
        assertSummary(empty, 0, 0, 0, 0);
        assertThat(empty.path("byOwner")).isEmpty();
        assertThat(empty.path("dailySeries").get(0).path("points")).hasSize(30);
        assertThat(empty.path("monthly")).hasSize(12);
        assertThat(get("presales-metrics", "", reader, 403).path("errorCode").asText()).isEqualTo("OPERATION_FORBIDDEN");
        assertThat(get("presales-metrics", "?projectId=" + RD, admin, 422)
                .path("errorCode").asText()).isEqualTo("VALIDATION_FAILED");
    }

    @Test
    void countsIncompleteAndCompletionsWithDatePrecedenceAndInactiveOptions() {
        var summary = get("presales-metrics", "", admin, 200);
        assertThat(summary.path("businessDate").asText()).isEqualTo(DAY.toString());
        var owners = summary.path("byOwner");
        assertOwner(find(owners, "ownerId", Long.toString(READER)), 2, 2, 3);
        assertOwner(find(owners, "ownerId", Long.toString(RETIRED)), 2, 1, 1);
        assertOwner(find(owners, "ownerId", "null"), 1, 1, 1);
        var active = summary.path("ownerOptions");
        assertThat(active).hasSize(1);
        assertThat(active.get(0).path("userId").asText()).isEqualTo(Long.toString(READER));
        var options = get("presales-metrics", "?includeInactive=true", admin, 200).path("ownerOptions");
        assertThat(options).hasSize(2);
        assertThat(find(options, "userId", Long.toString(RETIRED)).path("status").asText()).isEqualTo("DISABLED");
    }

    @Test
    void drillsFromCockpitPresalesSummaryAndOwnerCounts() {
        assertCockpitDrills("", "?pageSize=10", 3);
        assertCockpitDrills("?projectType=RD_PROJECT&projectId=" + RD, "?rdProjectId=" + RD, 2);
        assertCockpitDrills("?projectType=INTEGRATION_PROJECT&projectId=" + INTEGRATION,
                "?integrationProjectId=" + INTEGRATION, 2);
        assertCockpitDrills("?projectType=RD_PROJECT&projectId=" + EMPTY_RD, "?rdProjectId=" + EMPTY_RD, 0);
    }

    private void assertCockpitDrills(String scope, String query, int ownerCount) {
        var metrics = get("presales-metrics", scope, admin, 200);
        var monthStart = DAY.withDayOfMonth(1);
        String completed = "&status=RESOLVED,CLOSED&completedTo=" + DAY + "&completedFrom=";
        assertDrill(metrics, "total", query);
        assertDrill(metrics, "incomplete", query + OPEN);
        assertDrill(metrics, "monthTotal", query + "&proposedFrom=" + monthStart + "&proposedTo=" + DAY);
        assertDrill(metrics, "monthCompleted", query + completed + monthStart);
        assertThat(metrics.path("byOwner")).hasSize(ownerCount);
        for (var row : metrics.path("byOwner")) {
            String ownerQuery = query + ownerFilter(row.path("ownerId"));
            assertDrill(row, "incompleteCount", ownerQuery + OPEN);
            assertDrill(row, "monthCompleted", ownerQuery + completed + monthStart);
            assertDrill(row, "yearCompleted", ownerQuery + completed + DAY.withDayOfYear(1));
        }
    }

    @Test
    void drillsFromWorkbenchOpenAndOverduePresalesCounts() {
        jdbc.sql("UPDATE t_presales_support SET expected_completion_date=:due WHERE id=992231")
                .param("due", DAY.minusDays(1)).update();
        try {
            // A historical manual date is invisible in the workbench and its list drill-through.
            assertWorkbenchDrills(0);
            jdbc.sql("""
                    INSERT INTO t_presales_oa_source(support_id,workflow_type,danh,raw_rows,synced_at,
                        content_hash,applied_values,mapping_values)
                    SELECT id,workflow_type,support_no,
                        JSON_ARRAY(JSON_OBJECT('DANH',support_no,'YUJWCRQ',expected_completion_date)),
                        UTC_TIMESTAMP(3),SHA2(support_no,256),JSON_OBJECT(),
                        JSON_OBJECT('expectedState','VALUE','expectedDate',expected_completion_date)
                    FROM t_presales_support WHERE id=992231
                    """).update();
            assertWorkbenchDrills(1);
        } finally {
            jdbc.sql("DELETE FROM t_presales_oa_source WHERE support_id=992231").update();
            jdbc.sql("UPDATE t_presales_support SET expected_completion_date=NULL WHERE id=992231").update();
        }
    }

    private void assertWorkbenchDrills(int overdue) {
        var owners = getApi("/api/workbench/presales", admin, 200).path("currentByOwner");
        assertThat(owners).hasSize(3);
        assertThat(find(owners, "userId", Long.toString(READER)).path("overdueCount").asInt(-1)).isEqualTo(overdue);
        assertThat(find(owners, "userId", "null").path("overdueCount").asInt(-1)).isZero();
        for (var row : owners) {
            String query = "?pageSize=10" + OPEN + ownerFilter(row.path("userId"));
            assertDrill(row, "openCount", query);
            assertDrill(row, "overdueCount", query + "&overdue=true");
        }
    }

    private String ownerFilter(JsonNode owner) {
        return owner.isNull() ? "&unassignedOwner=true" : "&ownerId=" + owner.asText();
    }

    private void assertDrill(JsonNode counters, String metric, String query) {
        var list = getApi("/api/presales-supports" + query, admin, 200);
        assertThat(list.path("total").asInt(-1)).as(metric + " " + query)
                .isEqualTo(counters.required(metric).intValue());
    }

    @Test
    void reconstructsHistoryAndDeduplicatesSelectedOwnersForMonthlyTotals() {
        var summary = get("presales-metrics", "", admin, 200);
        assertThat(summary.path("missingEndDateCount").asInt()).isOne();
        var daily = summary.path("dailySeries").get(0).path("points");
        assertThat(daily).hasSize(30);
        assertDay(daily, 29, 1);
        assertDay(daily, 20, 2);
        assertDay(daily, 13, 3);
        assertDay(daily, 12, 2);
        assertDay(daily, 5, 4);
        assertDay(daily, 4, 3);
        assertDay(daily, 1, 3);
        assertDay(daily, 0, 4);
        assertMonth(summary.path("monthly"), 5, 1);

        String ids = "&includeInactive=true&ownerIds=" + READER + "&ownerIds=" + RETIRED;
        var selected = get("presales-metrics", "?includeTotal=false" + ids + "&ownerIds=" + READER, admin, 200);
        assertThat(selected.path("dailySeries")).hasSize(2);
        assertThat(selected.path("dailySeries").get(0).path("key").asText()).isEqualTo(Long.toString(READER));
        assertDay(selected.path("dailySeries").get(0).path("points"), 0, 2);
        assertDay(selected.path("dailySeries").get(1).path("points"), 1, 1);
        assertDay(selected.path("dailySeries").get(1).path("points"), 0, 2);
        assertMonth(selected.path("monthly"), 4, 1);

        var unassigned = get("presales-metrics", "?unassigned=true", admin, 200);
        assertThat(unassigned.path("missingEndDateCount").asInt()).isZero();
        assertThat(unassigned.path("dailySeries").get(0).path("key").asText()).isEqualTo("UNASSIGNED");
        assertDay(unassigned.path("dailySeries").get(0).path("points"), 0, 1);
        assertMonth(unassigned.path("monthly"), 1, 0);
    }

    @Test
    void explainsDailyTrendQueriesOnIsolatedFixtures() {
        var query = new OverviewQuery(access, new CurrentUser(ADMIN, "PS-ADMIN", "售前验收管理员", true))
                .put("historyStart", DAY.minusDays(29)).put("historyEnd", DAY.minusDays(1))
                .put("ownerIds", List.of(READER, RETIRED));
        String common = "EXPLAIN ANALYZE WITH RECURSIVE " + CockpitSql.presalesScope(query, null);
        for (String sql : List.of(PresalesCockpitReader.DAILY_SUMMARY + " GROUP BY d.trend_date",
                PresalesCockpitReader.DAILY_BY_OWNERS)) {
            var plan = query.bind(jdbc, common + sql).query(String.class).single();
            assertThat(plan).contains("actual time=");
            System.out.println("V06 售前近 30 天未完成趋势 EXPLAIN ANALYZE\n" + plan);
        }
    }

    private static void assertCount(JsonNode row, int total, int incomplete) {
        assertThat(row.path("total").asInt(-1)).isEqualTo(total);
        assertThat(row.path("incomplete").asInt(-1)).isEqualTo(incomplete);
    }

    private static void assertSummary(JsonNode row, int total, int incomplete, int monthTotal, int monthCompleted) {
        assertCount(row, total, incomplete);
        assertThat(row.path("monthTotal").asInt(-1)).isEqualTo(monthTotal);
        assertThat(row.path("monthCompleted").asInt(-1)).isEqualTo(monthCompleted);
    }

    private static void assertOwner(JsonNode row, int incomplete, int month, int year) {
        assertThat(row.path("incompleteCount").asInt(-1)).isEqualTo(incomplete);
        assertThat(row.path("monthCompleted").asInt(-1)).isEqualTo(month);
        assertThat(row.path("yearCompleted").asInt(-1)).isEqualTo(year);
    }

    private static void assertDay(JsonNode points, int daysAgo, int count) {
        var point = points.get(29 - daysAgo);
        assertThat(point.path("date").asText()).isEqualTo(DAY.minusDays(daysAgo).toString());
        assertThat(point.path("incomplete").asInt(-1)).isEqualTo(count);
    }

    private static void assertMonth(JsonNode points, int current, int previous) {
        assertThat(points).hasSize(12);
        var last = points.get(11);
        assertThat(last.path("month").asText()).isEqualTo("2028-02");
        assertThat(last.path("count").asInt(-1)).isEqualTo(current);
        assertThat(last.path("previousCount").asInt(-1)).isEqualTo(previous);
        assertThat(last.path("throughDate").asText()).isEqualTo("2028-02-29");
        assertThat(last.path("previousThroughDate").asText()).isEqualTo("2027-02-28");
    }

    private static JsonNode find(JsonNode rows, String field, String value) {
        return StreamSupport.stream(rows.spliterator(), false)
                .filter(row -> row.path(field).asText().equals(value)).findFirst().orElseThrow();
    }

    private JsonNode get(String resource, String query, String token, int status) {
        return getApi("/api/cockpit/" + resource + query, token, status);
    }

    private JsonNode getApi(String path, String token, int status) {
        var headers = new HttpHeaders();
        headers.setBearerAuth(token);
        var response = http.exchange(path, HttpMethod.GET,
                new HttpEntity<>(headers), JsonNode.class);
        assertThat(response.getStatusCode().value()).as(path).isEqualTo(status);
        return response.getBody().path("data");
    }

    private String login(String userNo) {
        var response = http.postForEntity("/api/auth/login", Map.of("userNo", userNo, "password", password), JsonNode.class);
        assertThat(response.getStatusCode().value()).isEqualTo(200);
        return response.getBody().path("data").path("accessToken").asText();
    }

    private void user(long id, String code, String name, String status, String hash, boolean isAdmin) {
        jdbc.sql("""
                INSERT INTO t_user(id,user_no,display_name,department_id,password_hash,status,is_system_admin,
                                   create_time,update_time)
                SELECT :id,:code,:name,id,:hash,:status,:admin,UTC_TIMESTAMP(3),UTC_TIMESTAMP(3)
                FROM t_department WHERE dept_no='ROOT'
                """).param("id", id).param("code", code).param("name", name).param("status", status)
                .param("hash", hash).param("admin", isAdmin).update();
    }

    private void projects() {
        for (long id : List.of(RD, EMPTY_RD)) {
            jdbc.sql("""
                    INSERT INTO t_rd_project(id,project_no,name,project_type,development_type,project_size,status,
                                             create_time,update_time)
                    VALUES (:id,CONCAT('PS-',:id),'售前验收研发项目','SOFTWARE','ITERATION','SMALL','IN_PROGRESS',
                            UTC_TIMESTAMP(3),UTC_TIMESTAMP(3))
                    """).param("id", id).update();
        }
        jdbc.sql("""
                INSERT INTO t_integration_project(id,project_no,name,customer_type_item_id,project_type,status,
                                                  create_time,update_time)
                SELECT :id,'PS-INTEGRATION','售前验收集成项目',i.id,'OTHER','IN_PROGRESS',UTC_TIMESTAMP(3),UTC_TIMESTAMP(3)
                FROM t_dictionary_item i JOIN t_dictionary d ON d.id=i.dictionary_id
                WHERE d.dict_code='CUSTOMER_TYPE' AND i.item_code='OA_UNCLASSIFIED'
                """).param("id", INTEGRATION).update();
    }

    private void supports() {
        support(992239, "IN_PROGRESS", DAY.minusDays(5), RD, INTEGRATION, null, null, null);
        jdbc.sql("UPDATE t_presales_support SET workflow_type='COM04' WHERE id=992239").update();
        support(992231, "IN_PROGRESS", DAY.minusDays(5), RD, INTEGRATION, null, null, null);
        support(992232, "RESOLVED", DAY.minusDays(11), RD, null, null, DAY.minusDays(1), null);
        support(992233, "CLOSED", DAY.minusDays(17), RD, INTEGRATION, DAY.minusDays(4),
                DAY.withMonth(1).withDayOfMonth(5), DAY.minusDays(2));
        support(992234, "CLOSED", DAY.minusDays(7), null, null, null, null, null);
        support(992235, "UNASSIGNED", DAY.minusMonths(4), null, null, null, null, null);
        support(992236, "IN_PROGRESS", DAY.plusDays(1), null, INTEGRATION, null, null, null);
        support(992237, "CLOSED", LocalDate.of(2027, 2, 27), null, null, null, null, LocalDate.of(2028, 1, 30));
        support(992238, "CLOSED", DAY.minusDays(20), null, null, null, null, DAY.minusDays(12));
        for (long id : List.of(992231L, 992232L, 992233L, 992237L)) owner(id, READER);
        for (long id : List.of(992232L, 992234L, 992236L)) owner(id, RETIRED);
    }

    private void support(long id, String status, LocalDate proposed, Long rd, Long integration, LocalDate actual,
                         LocalDate resolved, LocalDate closed) {
        jdbc.sql("""
                INSERT INTO t_presales_support(id,support_no,title,status,rd_project_id,integration_project_id,
                    proposed_by,proposed_on,requirement_html,actual_completion_date,resolved_on,closed_on,create_time,update_time)
                VALUES (:id,CONCAT('PS-',:id),'售前验收记录',:status,:rd,:integration,:reader,:proposed,
                        '<p>售前样本</p>',:actual,:resolved,:closed,UTC_TIMESTAMP(3),UTC_TIMESTAMP(3))
                """).param("id", id).param("status", status).param("rd", rd).param("integration", integration)
                .param("reader", READER).param("proposed", proposed).param("actual", actual).param("resolved", resolved)
                .param("closed", closed).update();
    }

    private void owner(long support, long user) {
        jdbc.sql("""
                INSERT INTO t_presales_support_participant(support_id,user_id,role,create_time)
                VALUES (:support,:user,'OWNER',UTC_TIMESTAMP(3))
                """).param("support", support).param("user", user).update();
    }

    @AfterAll
    void removeFixtures() {
        if (!fixtureCreated) return;
        jdbc.sql("DELETE FROM t_presales_support_participant WHERE support_id BETWEEN 992231 AND 992239").update();
        jdbc.sql("DELETE FROM t_presales_support WHERE id BETWEEN 992231 AND 992239").update();
        jdbc.sql("DELETE FROM t_integration_project WHERE id=992222").update();
        jdbc.sql("DELETE FROM t_rd_project WHERE id IN (992221,992223)").update();
        jdbc.sql("DELETE FROM t_operation_log WHERE actor_id BETWEEN 992211 AND 992213").update();
        jdbc.sql("DELETE FROM t_user WHERE id BETWEEN 992211 AND 992213").update();
    }
}
