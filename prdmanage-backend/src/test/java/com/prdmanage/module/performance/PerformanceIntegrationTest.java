package com.prdmanage.module.performance;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.prdmanage.common.BusinessClock;
import com.prdmanage.common.CurrentUser;
import com.prdmanage.module.access.ObjectAccessService;
import com.prdmanage.module.access.ObjectScopePolicy.SqlScope;
import com.prdmanage.module.access.TargetType;
import java.io.ByteArrayInputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.IntStream;
import java.util.stream.StreamSupport;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

@EnabledIfEnvironmentVariable(named = "PRD_PERFORMANCE_IT", matches = "true")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@DirtiesContext
class PerformanceIntegrationTest {

    private static final String SCHEMA = "prdmanage_performance_it";
    private static final String API = "/api/performance";
    private static final long ADMIN = 9_200_101;
    private static final long VIEWER = 9_200_102;
    private static final long ENGINEER = 9_007_199_254_741_993L;
    private static final long INHERITED = 9_200_103;
    private static final long DEPT_A = 9_200_111;
    private static final long DEPT_B = 9_200_112;
    private static final long ACL_ROLE = 9_200_121;
    private static final long CROSS_MONTH = 9_200_131;
    private static final long OA_CLOSURE = 9_200_132;
    private static final long HISTORICAL = 9_200_133;
    private static final long REOPENED = 9_200_134;
    private static final long LEGACY = 9_200_135;
    private static final LocalDate TODAY = LocalDate.of(2026, 11, 15);

    @Autowired JdbcTemplate jdbc;
    @Autowired JdbcClient sql;
    @Autowired ObjectAccessService access;
    @Autowired ObjectMapper json;
    @LocalServerPort int port;

    private final HttpClient client = HttpClient.newHttpClient();
    private boolean fixtureStarted;
    private String adminToken;
    private String viewerToken;

    @DynamicPropertySource
    static void isolation(DynamicPropertyRegistry properties) {
        assertThat(System.getenv("PRD_DB_NAME")).isEqualTo(SCHEMA);
        int mysql = isolatedPort("PRD_DB_PORT", 3306, 13327);
        int redis = isolatedPort("PRD_REDIS_PORT", 6379, 16327);
        properties.add("spring.datasource.url", () -> "jdbc:mysql://127.0.0.1:" + mysql + "/" + SCHEMA
                + "?connectionTimeZone=UTC&forceConnectionTimeZoneToSession=true");
        properties.add("spring.data.redis.host", () -> "127.0.0.1");
        properties.add("spring.data.redis.port", () -> redis);
        String prefix = "performance-it:" + UUID.randomUUID() + ":";
        properties.add("prdmanage.redis-prefix", () -> prefix);
        String filesRoot = System.getenv("PRD_FILES_ROOT");
        assertThat(filesRoot).as("验收专用私有文件目录").isNotBlank();
        Path files = Path.of(filesRoot);
        assertThat(files).isAbsolute().isDirectory();
        properties.add("prdmanage.files.root", files::toString);
        properties.add("prdmanage.files.cleanup-interval", () -> "PT24H");
    }

    private static int isolatedPort(String variable, int standardPort, int workspacePort) {
        String value = System.getenv(variable);
        assertThat(value).matches("[1-9][0-9]{0,4}");
        int result = Integer.parseInt(value);
        assertThat(result).isBetween(1024, 65535).isNotIn(standardPort, workspacePort);
        return result;
    }

    @BeforeAll
    void prepare() throws Exception {
        assertThat(jdbc.queryForObject("SELECT DATABASE()", String.class)).isEqualTo(SCHEMA);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM t_issue", Integer.class)).isZero();
        fixtureStarted = true;
        String password = UUID.randomUUID().toString();
        String digest = new BCryptPasswordEncoder().encode(password);
        createPeople(digest);
        createIssues();
        adminToken = login("performance-admin", password);
        viewerToken = login("performance-viewer", password);
    }

    @Test
    void reconcilesSixMetricsAcrossClosureSourcesAndReopenedHistory() throws Exception {
        var october = row("2026-10", adminToken);
        assertCounts(october, 3, 1, 4, 2, 0, 2);
        assertMetrics("2026-10", october, adminToken);
        assertThat(issueIds("2026-10", "INCOMPLETE", adminToken)).containsExactlyInAnyOrder(CROSS_MONTH, REOPENED);
        var completed = issues("2026-10", "COMPLETED", adminToken).path("items");
        assertThat(dateOf(completed, OA_CLOSURE)).isEqualTo("2026-10-09");
        assertThat(dateOf(completed, LEGACY)).isEqualTo("2026-10-01");
        var november = row("2026-11", adminToken);
        assertCounts(november, 0, 2, 2, 1, 1, 1);
        assertMetrics("2026-11", november, adminToken);
        assertThat(dateOf(issues("2026-11", "COMPLETED", adminToken).path("items"), CROSS_MONTH))
                .isEqualTo("2026-11-02");
        assertThat(issueIds("2026-11", "INCOMPLETE", adminToken)).containsExactly(REOPENED);
        var historical = row("2025-05", adminToken);
        assertCounts(historical, 1, 0, 1, 1, 0, 0);
        assertThat(dateOf(issues("2025-05", "COMPLETED", adminToken).path("items"), HISTORICAL))
                .isEqualTo("2025-05-14");
    }

    @Test
    void scoresEveryOverdueDayAndRespectsTheCurrentMonthCutoff() throws Exception {
        var fromDefaultMonth = get(API, adminToken, 200).path("data");
        assertThat(fromDefaultMonth.path("month").textValue()).isEqualTo("2026-11");
        var november = get(API + "/users/" + ENGINEER + "/score-detail", adminToken, 200).path("data");
        assertThat(november.path("statEndDate").asText()).isEqualTo("2026-11-15");
        assertThat(november.path("baseScore").asDouble()).isEqualTo(30);
        assertThat(november.path("overdueDeduction").asDouble()).isEqualTo(11.5);
        assertThat(november.path("noOverdueBonus").asDouble()).isZero();
        assertThat(november.path("applicationBonus").asDouble()).isZero();
        assertThat(november.path("score").asDouble()).isEqualTo(18.5);
        assertThat(november.path("score").asDouble()).isEqualTo(row("2026-11", adminToken).path("score").asDouble());
        var penalties = november.path("penalties");
        assertThat(penalties).hasSize(2);
        assertThat(byId(penalties, CROSS_MONTH).path("deduction").asDouble()).isEqualTo(1.5);
        assertThat(byId(penalties, REOPENED).path("deduction").asDouble()).isEqualTo(10);
        var october = get(API + "/users/" + ENGINEER + "/score-detail?month=2026-10", adminToken, 200).path("data");
        assertThat(october.path("statEndDate").asText()).isEqualTo("2026-10-31");
        assertThat(october.path("overdueDeduction").asDouble()).isEqualTo(3.0);
    }

    @Test
    void appliesEngineerMembershipAndBothDataScopes() throws Exception {
        var admin = get(API + "?includeInactive=true", adminToken, 200).path("data");
        assertThat(admin.path("total").asInt()).isEqualTo(2);
        assertThat(StreamSupport.stream(admin.path("items").spliterator(), false)
                .map(item -> item.path("userId").textValue())).containsExactlyInAnyOrder("" + ENGINEER, "" + INHERITED);
        var viewer = get(API + "?includeInactive=true", viewerToken, 200).path("data");
        assertThat(viewer.path("total").asInt()).isOne();
        assertCounts(row("2026-10", viewerToken), 1, 0, 1, 0, 0, 1);
        assertThat(issueIds("2026-10", "TOTAL", viewerToken)).containsExactly(REOPENED);
        get(API + "/users/" + INHERITED + "/score-detail", viewerToken, 404);
        get(API + "/users/" + VIEWER + "/issues?metric=TOTAL", adminToken, 404);
        get(API + "?month=2026-13", adminToken, 422);
        get(API + "/users/" + ENGINEER + "/issues?metric=INVALID", adminToken, 422);
    }

    @Test
    void exportsMatchingDataThroughBothAuthorizedEntrypoints() throws Exception {
        var direct = send(API + "/exports", adminToken, exportBody("CSV", false), 200);
        var generic = send("/api/exports", adminToken, exportBody("CSV", true), 200);
        assertThat(direct.body()).isEqualTo(generic.body());
        assertThat(new String(direct.body(), StandardCharsets.UTF_8)).contains("绩效验收研发", "27.0")
                .doesNotContain("performance-inherited");
        var workbookDirect = send(API + "/exports", adminToken, exportBody("XLSX", false), 200);
        var workbookGeneric = send("/api/exports", adminToken, exportBody("XLSX", true), 200);
        assertThat(workbookRows(workbookDirect.body())).isEqualTo(workbookRows(workbookGeneric.body()));
        send(API + "/exports", viewerToken, exportBody("CSV", false), 403);
        send("/api/exports", viewerToken, exportBody("XLSX", true), 403);
    }

    @Test
    void explainsActualMonthlyAggregateWithBothDataScopes() {
        var actor = new CurrentUser(VIEWER, "performance-viewer", "绩效验收查看员", false);
        var issueScope = access.scope(actor, TargetType.ISSUE, "i");
        var departmentScope = new SqlScope("u.department_id IN (:performanceDepartmentIds)",
                Map.of("performanceDepartmentIds", List.of(DEPT_A)));
        var filter = new PerformanceMapper.PeopleFilter(null, true, departmentScope, null);
        var query = PerformanceMapper.totalsQuery(filter, PerformanceTypes.Period.of("2026-11", TODAY), issueScope, 0, 10);
        String explain = sql.sql("EXPLAIN ANALYZE " + query.sql()).params(query.parameters()).query(String.class).single();
        assertThat(explain).contains("actual time=", "owner");
        System.out.println("绩效月度汇总 EXPLAIN ANALYZE\n" + explain);
    }

    private Map<String, Object> exportBody(String format, boolean generic) {
        Map<String, Object> request = new LinkedHashMap<>();
        if (generic) request.put("resource", "performance");
        request.put("filters", Map.of("month", "2026-10", "q", "performance-engineer", "includeInactive", false));
        request.put("scope", "FILTERED_ALL");
        request.put("format", format);
        return request;
    }

    private static List<List<String>> workbookRows(byte[] bytes) throws Exception {
        try (var workbook = new XSSFWorkbook(new ByteArrayInputStream(bytes))) {
            return StreamSupport.stream(workbook.getSheetAt(0).spliterator(), false)
                    .map(row -> StreamSupport.stream(row.spliterator(), false)
                            .map(cell -> cell.getStringCellValue()).toList()).toList();
        }
    }

    private void assertMetrics(String month, JsonNode row, String token) throws Exception {
        var metrics = List.of("APPLIED", "CARRIED_OVER", "TOTAL", "COMPLETED", "OVERDUE_COMPLETED", "INCOMPLETE");
        var counts = counts(row);
        for (int i = 0; i < metrics.size(); i++) {
            assertThat(issues(month, metrics.get(i), token).path("total").asInt()).as(metrics.get(i)).isEqualTo(counts.get(i));
        }
    }

    private static void assertCounts(JsonNode row, Integer... expected) {
        var actual = counts(row);
        assertThat(actual).containsExactly(expected);
        assertThat(actual.get(2)).isEqualTo(actual.get(0) + actual.get(1)).isEqualTo(actual.get(3) + actual.get(5));
    }

    private static List<Integer> counts(JsonNode row) {
        return List.of("appliedCount", "carriedOverCount", "totalCount", "completedCount", "overdueCompletedCount", "incompleteCount")
                .stream().map(field -> row.path(field).asInt(-1)).toList();
    }

    private JsonNode row(String month, String token) throws Exception {
        var data = get(API + "?month=" + month + "&q=performance-engineer", token, 200).path("data");
        assertThat(data.path("total").asInt()).isOne();
        var row = data.path("items").get(0);
        assertThat(row.path("userId").textValue()).isEqualTo("" + ENGINEER);
        return row;
    }

    private JsonNode issues(String month, String metric, String token) throws Exception {
        return get(API + "/users/" + ENGINEER + "/issues?month=" + month + "&metric=" + metric, token, 200).path("data");
    }

    private List<Long> issueIds(String month, String metric, String token) throws Exception {
        var items = issues(month, metric, token).path("items");
        return StreamSupport.stream(items.spliterator(), false).map(issue -> issue.path("id").asLong()).toList();
    }

    private static String dateOf(JsonNode items, long id) {
        return byId(items, id).path("effectiveCloseDate").textValue();
    }

    private static JsonNode byId(JsonNode items, long id) {
        return IntStream.range(0, items.size()).mapToObj(items::get)
                .filter(item -> item.path("id").asText().equals("" + id)).findFirst().orElseThrow();
    }

    private JsonNode get(String path, String token, int expected) throws Exception {
        return json.readTree(send(path, token, null, expected).body());
    }

    private String login(String userNo, String password) throws Exception {
        var result = send("/api/auth/login", null, Map.of("userNo", userNo, "password", password), 200);
        return json.readTree(result.body()).path("data").path("accessToken").textValue();
    }

    private HttpResponse<byte[]> send(String path, String token, Map<String, ?> body, int expected) throws Exception {
        var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path));
        if (token != null) request.header("Authorization", "Bearer " + token);
        if (body != null) request.header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body)));
        var response = client.send(request.build(), HttpResponse.BodyHandlers.ofByteArray());
        assertThat(response.statusCode()).as(path).isEqualTo(expected);
        return response;
    }

    private void createPeople(String digest) {
        department(DEPT_A, "performance-dept-a");
        department(DEPT_B, "performance-dept-b");
        user(ADMIN, "performance-admin", "绩效验收管理员", DEPT_A, true, "ACTIVE", digest);
        user(VIEWER, "performance-viewer", "绩效验收查看员", DEPT_A, false, "ACTIVE", digest);
        user(ENGINEER, "performance-engineer", "绩效验收研发", DEPT_A, false, "ACTIVE", digest);
        user(INHERITED, "performance-inherited", "绩效验收继承角色", DEPT_B, false, "DISABLED", null);
        jdbc.update("""
                INSERT INTO t_user_role(user_id,role_id,create_time)
                SELECT ?,id,UTC_TIMESTAMP(3) FROM t_role WHERE role_code='RD_ENGINEER'
                """, ENGINEER);
        jdbc.update("""
                INSERT INTO t_department_role(department_id,role_id,create_time)
                SELECT ?,id,UTC_TIMESTAMP(3) FROM t_role WHERE role_code='RD_ENGINEER'
                """, DEPT_B);
        jdbc.update("""
                INSERT INTO t_role(id,role_code,name,role_source,status,create_time,update_time)
                VALUES (?,'PERFORMANCE_IT_VIEWER','绩效范围验收','CUSTOM','ACTIVE',UTC_TIMESTAMP(3),UTC_TIMESTAMP(3))
                """, ACL_ROLE);
        jdbc.update("INSERT INTO t_user_role(user_id,role_id,create_time) VALUES (?,?,UTC_TIMESTAMP(3))", VIEWER, ACL_ROLE);
        grant("PERFORMANCE", "DEPT_ONLY");
        grant("ISSUE", "SELF");
    }

    private void grant(String module, String scope) {
        jdbc.update("""
                INSERT INTO t_role_permission(role_id,module_code,permission_kind,permission_code,create_time)
                VALUES (?,?,'ACTION','VIEW',UTC_TIMESTAMP(3))
                """, ACL_ROLE, module);
        jdbc.update("""
                INSERT INTO t_role_data_scope(role_id,module_code,scope_code,create_time,update_time)
                VALUES (?,?,?,UTC_TIMESTAMP(3),UTC_TIMESTAMP(3))
                """, ACL_ROLE, module, scope);
    }

    private void department(long id, String code) {
        jdbc.update("""
                INSERT INTO t_department(id,parent_id,dept_no,name,status,create_time,update_time)
                SELECT ?,id,?,?,'ACTIVE',UTC_TIMESTAMP(3),UTC_TIMESTAMP(3) FROM t_department WHERE dept_no='ROOT'
                """, id, code, code);
    }

    private void user(long id, String account, String name, long department, boolean admin, String status, String digest) {
        jdbc.update("""
                INSERT INTO t_user(id,user_no,display_name,department_id,status,is_system_admin,password_hash,create_time,update_time)
                VALUES (?,?,?,?,?,?,?,UTC_TIMESTAMP(3),UTC_TIMESTAMP(3))
                """, id, account, name, department, status, admin, digest);
    }

    private void createIssues() {
        issue(CROSS_MONTH, "CLOSED", "2026-10-12", "2026-10-30", "2026-10-31", "2026-11-02", "2026-11-02 01:00:00");
        issue(OA_CLOSURE, "CLOSED", "2026-10-07", "2026-10-10", "2026-10-09", null, "2026-11-01 01:00:00");
        issue(HISTORICAL, "CLOSED", "2025-05-01", "2025-05-20", "2025-05-14", "2026-11-04", "2026-11-04 01:00:00");
        issue(REOPENED, "IN_PROGRESS", "2026-10-05", "2026-10-26", null, null, "2026-11-05 01:00:00");
        issue(LEGACY, "CLOSED", "2026-09-29", null, null, null, "2026-09-30 16:30:00");
        participant(REOPENED, VIEWER);
        jdbc.update("""
                INSERT INTO t_issue_oa_source(issue_id,danh,raw_rows,synced_at,content_hash,applied_values)
                VALUES (?,'PERF-IT-OA',JSON_ARRAY(JSON_OBJECT('LIUCZT','已归档')),UTC_TIMESTAMP(3),REPEAT('a',64),JSON_OBJECT())
                """, OA_CLOSURE);
        jdbc.update("""
                INSERT INTO t_operation_log(actor_id,target_type,target_id,action,create_time)
                VALUES (?,'ISSUE',?,'HISTORICAL_STATUS','2026-11-04 01:00:00')
                """, ADMIN, HISTORICAL);
        jdbc.update("""
                INSERT INTO t_issue_transition(issue_id,actor_id,action,from_status,to_status,create_time) VALUES
                (?,?,'CLOSE','RESOLVED','CLOSED','2026-10-28 01:00:00'),
                (?,?,'REOPEN','CLOSED','IN_PROGRESS','2026-11-05 01:00:00')
                """, REOPENED, ADMIN, REOPENED, ADMIN);
    }

    private void issue(long id, String status, String proposed, String due, String actual, String closed, String update) {
        jdbc.update("""
                INSERT INTO t_issue(id,issue_no,title,type,status,proposed_by,proposed_on,expected_completion_date,
                    actual_completion_date,closed_on,problem_html,create_time,update_time)
                VALUES (?,?,'绩效验收工单','REQUIREMENT',?,?,?,?,?,?,'',UTC_TIMESTAMP(3),?)
                """, id, "PERF-IT-" + id, status, ENGINEER, proposed, due, actual, closed, update);
        participant(id, ENGINEER);
    }

    private void participant(long issue, long user) {
        jdbc.update("INSERT INTO t_issue_participant(issue_id,role,user_id,create_time) VALUES (?,'OWNER',?,UTC_TIMESTAMP(3))",
                issue, user);
    }

    @AfterAll
    void clearFixtures() {
        if (!fixtureStarted) return;
        jdbc.update("DELETE FROM t_issue_transition WHERE issue_id BETWEEN ? AND ?", CROSS_MONTH, LEGACY);
        jdbc.update("DELETE FROM t_operation_log WHERE actor_id IN (?,?)", ADMIN, VIEWER);
        jdbc.update("DELETE FROM t_issue_oa_source WHERE issue_id=?", OA_CLOSURE);
        jdbc.update("DELETE FROM t_issue_participant WHERE issue_id BETWEEN ? AND ?", CROSS_MONTH, LEGACY);
        jdbc.update("DELETE FROM t_issue WHERE id BETWEEN ? AND ?", CROSS_MONTH, LEGACY);
        jdbc.update("DELETE FROM t_user_role WHERE user_id IN (?,?,?,?)", ADMIN, VIEWER, ENGINEER, INHERITED);
        jdbc.update("DELETE FROM t_user WHERE id IN (?,?,?,?)", ADMIN, VIEWER, ENGINEER, INHERITED);
        jdbc.update("DELETE FROM t_department_role WHERE department_id IN (?,?)", DEPT_A, DEPT_B);
        jdbc.update("DELETE FROM t_department WHERE id IN (?,?)", DEPT_A, DEPT_B);
        jdbc.update("DELETE FROM t_role WHERE id=?", ACL_ROLE);
    }

    @TestConfiguration
    static class FixedClock {
        @Bean @Primary BusinessClock performanceClock() {
            return new BusinessClock() {
                @Override public LocalDate businessDate() { return TODAY; }
            };
        }
    }
}
