package com.prdmanage.module.system;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.prdmanage.common.BusinessClock;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;

@EnabledIfEnvironmentVariable(named = "PRD_PROFILE_IT", matches = "true")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class PersonProfileIntegrationTest {

    private static final String SCHEMA = "prdmanage_profile_it";
    private static final long OWNER = 9_007_199_254_740_993L;
    private static final long READER = 8_080_002;
    private static final long ADMIN = 8_080_003;
    private static final LocalDate TODAY = LocalDate.of(2026, 11, 30);
    private static final String PROFILE = "/api/users/" + OWNER + "/profile";
    private static final List<String> METRICS = List.of("inProgress", "overdue", "superOverdue",
            "monthCompleted", "yearCompleted");

    @TempDir static java.nio.file.Path files;
    @Autowired JdbcTemplate jdbc;
    @Autowired ObjectMapper json;
    @LocalServerPort int port;

    private final HttpClient http = HttpClient.newHttpClient();
    private boolean fixturesStarted;

    @DynamicPropertySource
    static void isolated(DynamicPropertyRegistry properties) {
        assertThat(System.getenv("PRD_DB_NAME")).isEqualTo(SCHEMA);
        int mysql = isolatedPort("PRD_DB_PORT", 13327, 3306);
        int redis = isolatedPort("PRD_REDIS_PORT", 16327, 6379);
        properties.add("spring.datasource.url", () -> "jdbc:mysql://127.0.0.1:" + mysql + "/" + SCHEMA
                + "?connectionTimeZone=UTC&forceConnectionTimeZoneToSession=true");
        properties.add("spring.data.redis.host", () -> "127.0.0.1");
        properties.add("spring.data.redis.port", () -> redis);
        String prefix = "profile-it:" + UUID.randomUUID() + ":";
        properties.add("prdmanage.redis-prefix", () -> prefix);
        properties.add("prdmanage.files.root", () -> files.toString());
        properties.add("prdmanage.cockpit.issue-super-overdue-days", () -> 7);
    }

    private static int isolatedPort(String name, int workspace, int defaultPort) {
        assertThat(System.getenv(name)).matches("[1-9][0-9]{0,4}");
        int result = Integer.parseInt(System.getenv(name));
        assertThat(result).isBetween(1024, 65535).isNotIn(workspace, defaultPort);
        return result;
    }

    @Test
    void profilesAndDrilldownsAgreeForBothRoles() throws Exception {
        assertThat(jdbc.queryForObject("SELECT DATABASE()", String.class)).isEqualTo(SCHEMA);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM t_rd_task", Integer.class)).isZero();
        fixturesStarted = true;
        String password = UUID.randomUUID().toString();
        String digest = new BCryptPasswordEncoder().encode(password);
        person(OWNER, "profile-owner", "DISABLED", false, null);
        person(READER, "profile-reader", "ACTIVE", false, digest);
        person(ADMIN, "profile-admin", "ACTIVE", true, digest);
        tickets("t_issue", "issue_id", "issue_no", "problem_html", true);
        tickets("t_presales_support", "support_id", "support_no", "requirement_html", false);
        tasks();

        get(PROFILE, null, 401);
        String reader = login("profile-reader", password);
        assertThat(get("/api/users/" + OWNER, reader, 403).path("data").path("errorCode").asText()).isEqualTo("OPERATION_FORBIDDEN");
        assertThat(get("/api/users/9000000/profile", reader, 404).path("data").path("errorCode").asText())
                .isEqualTo("RESOURCE_NOT_FOUND");
        JsonNode option = get("/api/users/options?userId=" + OWNER, reader, 200).path("data").path("items").get(0);
        assertThat(option.path("userId").textValue()).isEqualTo(Long.toString(OWNER));
        assertThat(option.path("status").textValue()).isEqualTo("DISABLED");
        assertThat(option.path("departmentName").textValue()).isNotBlank();
        for (String token : List.of(reader, login("profile-admin", password))) {
            JsonNode data = get(PROFILE, token, 200).path("data");
            assertThat(data.path("id").textValue()).isEqualTo(Long.toString(OWNER));
            assertThat(data.path("userNo").textValue()).isEqualTo("profile-owner");
            assertThat(data.path("departmentName").textValue()).isNotBlank();
            assertThat(data.has("systemAdmin") || data.has("sessionEpoch") || data.has("passwordSet")).isFalse();
            reconcile(data.path("issues"), "/api/issues", "", token, List.of(2, 3, 2, 1, 2));
            reconcile(data.path("presales"), "/api/presales-supports", "", token, List.of(2, 3, 2, 1, 2));
            reconcile(data.path("rdTasks"), "/api/tasks", "&mine=false", token, List.of(2, 3, 1, 1, 2));
            assertThat(total("/api/tasks?ownerId=" + OWNER + "&status=IN_PROGRESS", token)).isZero();
        }
    }

    @AfterEach
    void clearFixtures() {
        if (!fixturesStarted) return;
        jdbc.update("DELETE FROM t_rd_task_participant WHERE task_id BETWEEN 8083000 AND 8083007");
        jdbc.update("DELETE FROM t_rd_task WHERE id BETWEEN 8083000 AND 8083007");
        jdbc.update("DELETE FROM t_rd_project WHERE id=8082003");
        jdbc.update("DELETE FROM t_rd_project WHERE id IN (8082001,8082002)");
        jdbc.update("DELETE FROM t_issue_participant WHERE issue_id BETWEEN 8081000 AND 8081004");
        jdbc.update("DELETE FROM t_issue WHERE id BETWEEN 8081000 AND 8081004");
        jdbc.update("DELETE FROM t_presales_support_participant WHERE support_id BETWEEN 8081000 AND 8081004");
        jdbc.update("DELETE FROM t_presales_support WHERE id BETWEEN 8081000 AND 8081004");
        jdbc.update("DELETE FROM t_operation_log WHERE actor_id IN (?,?)", READER, ADMIN);
        jdbc.update("DELETE FROM t_user WHERE id IN (?,?,?)", OWNER, READER, ADMIN);
    }

    private void reconcile(JsonNode stats, String path, String mine, String token, List<Integer> expected) throws Exception {
        var queries = List.of("status=IN_PROGRESS", "overdue=true", "superOverdue=true",
                "completedFrom=2026-11-01&completedTo=" + TODAY, "completedFrom=2026-01-01&completedTo=" + TODAY);
        for (int i = 0; i < METRICS.size(); i++) {
            String metric = METRICS.get(i);
            int count = stats.path(metric).asInt(-1);
            assertThat(count).as(path + " " + metric).isEqualTo(expected.get(i));
            assertThat(total(path + "?ownerId=" + OWNER + mine + "&" + queries.get(i), token))
                    .as(path + " drilldown " + metric).isEqualTo(count);
        }
    }

    private void person(long id, String account, String status, boolean admin, String passwordHash) {
        jdbc.update("""
                INSERT INTO t_user(id,user_no,display_name,department_id,status,is_system_admin,password_hash,create_time,update_time)
                SELECT ?,?,'验收人员',id,?,?,?,UTC_TIMESTAMP(3),UTC_TIMESTAMP(3) FROM t_department WHERE dept_no='ROOT'
                """, id, account, status, admin, passwordHash);
    }

    private void tickets(String table, String fk, String no, String body, boolean issue) {
        var samples = List.of(new Sample("IN_PROGRESS", -9, null), new Sample("IN_PROGRESS", -2, null),
                new Sample("RESOLVED", -8, "2026-11-30"), new Sample("CLOSED", -12, "2026-05-01"),
                new Sample("IN_PROGRESS", -10, null));
        for (int i = 0; i < samples.size(); i++) {
            Sample sample = samples.get(i);
            long id = 8_081_000L + i;
            String sql = """
                    INSERT INTO %s(id,%s,title,status,proposed_by,proposed_on,%s,expected_completion_date,
                        resolved_on,create_time,update_time%s)
                    VALUES (?,?,'验收工单',?,?,'2026-01-01','<p>验收</p>',?,?,UTC_TIMESTAMP(3),UTC_TIMESTAMP(3)%s)
                    """.formatted(table, no, body, issue ? ",type" : "", issue ? ",'BUG'" : "");
            jdbc.update(sql, id, "PROFILE-IT-" + id, sample.status(), READER,
                    TODAY.plusDays(sample.dueOffset()), sample.completed());
            participant(table, fk, id, i == 4 ? READER : OWNER);
            if (i == 4) {
                jdbc.update("INSERT INTO " + table + "_participant(" + fk + ",role,user_id,create_time)"
                        + " VALUES (?,'REVIEWER',?,UTC_TIMESTAMP(3))", id, OWNER);
            }
        }
    }

    private void tasks() {
        project(8_082_001, null, false);
        project(8_082_002, null, true);
        project(8_082_003, 8_082_002L, false);
        var samples = List.of(new Sample("IN_PROGRESS", -9, null), new Sample("IN_PROGRESS", 2, null),
                new Sample("NOT_STARTED", -2, null), new Sample("NOT_STARTED", -7, null),
                new Sample("COMPLETED", -10, "2026-11-25"), new Sample("COMPLETED", -20, "2026-05-01"),
                new Sample("IN_PROGRESS", -11, null), new Sample("IN_PROGRESS", -10, null));
        for (int i = 0; i < samples.size(); i++) {
            Sample sample = samples.get(i);
            long id = 8_083_000 + i;
            jdbc.update("""
                    INSERT INTO t_rd_task(id,project_id,task_no,name,status,planned_end_date,actual_end_date,create_time,update_time)
                    VALUES (?,?,?,'验收研发任务',?,?,?,UTC_TIMESTAMP(3),UTC_TIMESTAMP(3))
                    """, id, i == 6 ? 8_082_003 : 8_082_001, "PROFILE-IT-" + id,
                    sample.status(), TODAY.plusDays(sample.dueOffset()), sample.completed());
            participant("t_rd_task", "task_id", id, i == 7 ? READER : OWNER);
        }
    }

    private void project(long id, Long parent, boolean archived) {
        jdbc.update("""
                INSERT INTO t_rd_project(id,project_no,name,parent_id,project_type,development_type,project_size,
                    status,archived_at,create_time,update_time)
                VALUES (?,?,'验收研发项目',?,'SOFTWARE','ITERATION','SMALL','IN_PROGRESS',
                    IF(?,UTC_TIMESTAMP(3),NULL),UTC_TIMESTAMP(3),UTC_TIMESTAMP(3))
                """, id, "PROFILE-IT-" + id, parent, archived);
    }

    private void participant(String table, String fk, long id, long person) {
        jdbc.update("INSERT INTO " + table + "_participant(" + fk + ",role,user_id,create_time)"
                + " VALUES (?,'OWNER',?,UTC_TIMESTAMP(3))", id, person);
    }

    private int total(String path, String token) throws Exception {
        return get(path, token, 200).path("data").path("total").asInt(-1);
    }

    private String login(String account, String password) throws Exception {
        var payload = json.writeValueAsBytes(Map.of("userNo", account, "password", password));
        var request = HttpRequest.newBuilder(uri("/api/auth/login")).header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofByteArray(payload)).build();
        return send(request, 200).path("data").path("accessToken").textValue();
    }

    private JsonNode get(String path, String token, int status) throws Exception {
        var request = HttpRequest.newBuilder(uri(path));
        if (token != null) request.header("Authorization", "Bearer " + token);
        return send(request.GET().build(), status);
    }

    private URI uri(String path) {
        return URI.create("http://127.0.0.1:" + port + path);
    }

    private JsonNode send(HttpRequest request, int status) throws Exception {
        var response = http.send(request, HttpResponse.BodyHandlers.ofByteArray());
        assertThat(response.statusCode()).as(request.uri().getPath()).isEqualTo(status);
        return json.readTree(response.body());
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class FixedBusinessDate {
        @Bean
        @Primary
        BusinessClock testBusinessClock() {
            return new BusinessClock() {
                @Override
                public LocalDate businessDate() {
                    return TODAY;
                }
            };
        }
    }

    private record Sample(String status, int dueOffset, String completed) {
    }
}
