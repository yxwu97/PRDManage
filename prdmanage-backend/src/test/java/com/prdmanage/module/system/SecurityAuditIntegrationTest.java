package com.prdmanage.module.system;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.reset;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.SpyBean;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.util.AopTestUtils;
import org.springframework.test.context.DynamicPropertySource;

@EnabledIfEnvironmentVariable(named = "PRD_AUDIT_IT", matches = "true")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class SecurityAuditIntegrationTest {
    private static final String SCHEMA = "prdmanage_security_audit_it";
    private static final String AUDIT = "/system/security-audit";
    private static final long ADMIN = 9068131L;
    private static final long READER = 9068132L;
    private static final long PROJECT = 9068133L;
    private static final long HISTORY = 9_007_199_254_740_993L;
    private static final String COMMENTS = "/rd-projects/" + PROJECT + "/comments";
    private static final String REDIS_PREFIX = "audit-it:" + UUID.randomUUID() + ":";

    @TempDir static Path files;
    @Autowired JdbcClient jdbc;
    @Autowired ObjectMapper json;
    @Autowired StringRedisTemplate redis;
    @SpyBean OperationAudit writes;
    @LocalServerPort int port;

    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build();
    private final String password = UUID.randomUUID().toString();
    private long department;
    private String admin;

    @DynamicPropertySource
    static void isolate(DynamicPropertyRegistry properties) {
        assertThat(System.getenv("PRD_DB_NAME")).isEqualTo(SCHEMA);
        int mysql = isolatedPort("PRD_DB_PORT", 13327, 3306);
        int redis = isolatedPort("PRD_REDIS_PORT", 16327, 6379);
        properties.add("spring.datasource.url", () -> "jdbc:mysql://127.0.0.1:" + mysql + "/" + SCHEMA
                + "?connectionTimeZone=UTC&forceConnectionTimeZoneToSession=true");
        properties.add("spring.data.redis.host", () -> "127.0.0.1");
        properties.add("spring.data.redis.port", () -> redis);
        properties.add("prdmanage.redis-prefix", () -> REDIS_PREFIX);
        properties.add("prdmanage.files.root", () -> files.toString());
    }

    @BeforeEach
    void prepare() throws Exception {
        assertThat(jdbc.sql("SELECT DATABASE()").query(String.class).single()).isEqualTo(SCHEMA);
        department = jdbc.sql("SELECT MIN(id) FROM t_department").query(Long.class).single();
        String hash = new BCryptPasswordEncoder().encode(password);
        person(ADMIN, true, hash);
        person(READER, false, hash);
        jdbc.sql("""
                INSERT IGNORE INTO t_rd_project(id,project_no,name,manager_id,project_type,development_type,
                    project_size,status,create_time,update_time)
                VALUES (:id,'AUDIT-IT','验收项目',:manager,'SOFTWARE','ITERATION','SMALL','NOT_STARTED',
                    UTC_TIMESTAMP(),UTC_TIMESTAMP())
                """).param("id", PROJECT).param("manager", ADMIN).update();
        admin = login(ADMIN);
    }

    @Test
    void employmentWritesTrackOnlyChangedFieldsAndKeepOldRequestBehavior() throws Exception {
        var create = userData("测试人事资料 " + UUID.randomUUID());
        create.put("initialPassword", password);
        create.putAll(Map.of("employmentStatus", "LEFT", "hireDate", "2024-01-01", "departureDate", "2025-03-01"));
        JsonNode user = call("POST", "/users", admin, create, 200);
        long id = user.path("id").asLong();
        String path = "/users/" + id;
        assertThat(user.path("employmentStatus").asText()).isEqualTo("LEFT");
        assertThat(user.path("departureDate").asText()).isEqualTo("2025-03-01");

        var update = userData(user.path("displayName").asText());
        update.put("version", user.path("version").asText());
        JsonNode preserved = call("POST", path, admin, update, 200);
        assertThat(preserved.path("departureDate").asText()).isEqualTo("2025-03-01");
        update.put("version", preserved.path("version").asText());
        update.putAll(Map.of("employmentStatus", "LEFT", "hireDate", "2024-01-02", "departureDate", "2025-03-01"));
        JsonNode dateOnly = call("POST", path, admin, update, 200);
        assertThat(auditMetadata(id).path("changedFields").toString()).isEqualTo("[\"hireDate\"]");

        update.put("version", dateOnly.path("version").asText());
        update.put("employmentStatus", "IN_SERVICE");
        update.put("departureDate", null);
        JsonNode employed = call("POST", path, admin, update, 200);
        JsonNode meta = auditMetadata(id);
        assertThat(meta.path("statusBefore").asText()).isEqualTo("LEFT");
        assertThat(meta.path("statusAfter").asText()).isEqualTo("IN_SERVICE");
        assertThat(meta.path("changedFields").toString()).contains("employmentStatus", "departureDate");
        assertThat(meta.toString()).doesNotContain("2025-03-01");
        assertThat(employed.path("departureDate").isNull()).isTrue();
        assertThat(employed.path("status").asText()).isEqualTo(user.path("status").asText());
        call("POST", path, admin, update, 409);
        update.put("version", employed.path("version").asText());
        update.put("hireDate", "2024-02-30");
        call("POST", path, admin, update, 422);
        update.put("hireDate", "2024-01-02");
        update.put("employmentStatus", "UNKNOWN");
        call("POST", path, admin, update, 422);
        update.put("employmentStatus", "LEFT");
        update.put("departureDate", "2023-12-31");
        call("POST", path, admin, update, 422);
    }

    @Test
    void authorizationBeijingDatePaginationAndMetadataProjection() throws Exception {
        call("GET", AUDIT, null, null, 401);
        String reader = login(READER);
        call("GET", AUDIT, reader, null, 403);
        call("GET", AUDIT + "?fromDate=2026-12-04&toDate=2026-12-03", admin, null, 422);
        call("GET", AUDIT + "?pageSize=0", admin, null, 422);
        for (int offset = 0; offset < 13; offset++) {
            String time = switch (offset) {
                case 0 -> "2026-12-02 15:59:59.999";
                case 12 -> "2026-12-03 16:00:00.000";
                default -> "2026-12-02 16:00:00.000";
            };
            historicalExport(offset, time);
        }
        String filter = AUDIT + "?actorId=" + ADMIN
                + "&targetType=EXPORT&action=EXPORT_REQUESTED&fromDate=2026-12-03&toDate=2026-12-03&pageSize=10";
        JsonNode first = call("GET", filter, admin, null, 200);
        JsonNode second = call("GET", filter + "&pageNum=2", admin, null, 200);
        assertThat(first.path("total").asInt()).isEqualTo(11);
        assertThat(first.path("items").get(0).path("id").textValue()).isEqualTo(Long.toString(HISTORY + 11));
        assertThat(second.path("items").get(0).path("id").textValue()).isEqualTo(Long.toString(HISTORY + 1));
        assertThat(first.path("items").get(0).path("targetId").textValue()).isEqualTo("0");
        assertThat(first.path("items").get(0).path("metadata").toString())
                .contains("\"resource\":\"tasks\"", "\"format\":\"CSV\"", "\"rowCount\":2")
                .doesNotContain("arbitrary-private-summary");
        int logouts = lastEntries("USER", READER, "LOGOUT");
        call("POST", "/auth/logout", reader, null, 200);
        call("POST", "/auth/logout", reader, null, 200);
        assertThat(lastEntries("USER", READER, "LOGOUT")).isEqualTo(logouts + 1);
        assertThat(lastEntries("USER", READER, "LOGIN")).isPositive();
        call("GET", "/auth/me", reader, null, 401);
    }

    @Test
    void commentReplayRemovalAndAuditFailureUseExistingTransaction() throws Exception {
        Map<String, Object> create = comment();
        var result = call("POST", COMMENTS, admin, create, 200);
        long id = result.path("id").asLong();
        assertThat(call("POST", COMMENTS, admin, create, 200).path("id").asLong()).isEqualTo(id);
        call("POST", COMMENTS + "/" + id, admin, Map.of("version", result.path("version").asText(),
                "body", List.of(Map.of("type", "text", "text", "编辑后的内容"))), 200);
        call("DELETE", COMMENTS + "/" + id, admin, null, 200);
        call("DELETE", COMMENTS + "/" + id, admin, null, 200);
        for (String action : List.of("CREATE", "UPDATE", "DELETE")) {
            assertThat(lastEntries("COMMENT", id, action)).isEqualTo(1);
        }
        JsonNode entry = call("GET", AUDIT + "?targetType=COMMENT&action=UPDATE", admin, null, 200).path("items").get(0);
        assertThat(entry.path("metadata").toString()).contains("RD_PROJECT", Long.toString(PROJECT))
                .doesNotContain("编辑后的内容");
        assertThat(entry.path("requestId").asText()).isNotBlank();

        int before = projectCommentCount();
        OperationAudit target = AopTestUtils.getUltimateTargetObject(writes);
        doThrow(new DataAccessResourceFailureException("模拟审核写入失败")).when(target)
                .record(eq(ADMIN), eq("COMMENT"), anyLong(), eq("CREATE"), any(JsonNode.class));
        try {
            call("POST", COMMENTS, admin, comment(), 503);
            assertThat(projectCommentCount()).isEqualTo(before);
        } finally {
            reset(target);
        }
    }

    @Test
    void auditFailureRevokesNewLoginAndLeavesExplicitLogoutRevoked() throws Exception {
        OperationAudit target = AopTestUtils.getUltimateTargetObject(writes);
        int sessions = redis.keys(REDIS_PREFIX + "session:*").size();
        int logins = lastEntries("USER", READER, "LOGIN");
        doThrow(new DataAccessResourceFailureException("模拟认证审核写入失败")).when(target)
                .record(eq(READER), eq("USER"), eq(READER), eq("LOGIN"));
        try {
            var denied = call("POST", "/auth/login", null, Map.of("userNo", account(READER), "password", password), 503);
            assertThat(denied.path("errorCode").asText()).isEqualTo("RETRYABLE_TRANSACTION_ERROR");
            assertThat(redis.keys(REDIS_PREFIX + "session:*")).hasSize(sessions);
            assertThat(lastEntries("USER", READER, "LOGIN")).isEqualTo(logins);
        } finally {
            reset(target);
        }

        String token = login(READER);
        int logouts = lastEntries("USER", READER, "LOGOUT");
        doThrow(new DataAccessResourceFailureException("模拟退出审核写入失败")).when(target)
                .record(eq(READER), eq("USER"), eq(READER), eq("LOGOUT"));
        try {
            call("POST", "/auth/logout", token, null, 200);
            call("GET", "/auth/me", token, null, 401);
            assertThat(lastEntries("USER", READER, "LOGOUT")).isEqualTo(logouts);
        } finally {
            reset(target);
        }
    }

    private void historicalExport(int offset, String time) {
        jdbc.sql("""
                INSERT IGNORE INTO t_operation_log(id,actor_id,target_type,target_id,action,change_summary,create_time)
                VALUES (:id,:actor,'EXPORT',0,'EXPORT_REQUESTED',:summary,:time)
                """).param("id", HISTORY + offset).param("actor", ADMIN).param("time", time)
                .param("summary", """
                    {"resource":"tasks","format":"CSV","scope":"FILTERED_ALL","rowCount":2,
                     "requestBody":"arbitrary-private-summary"}
                    """).update();
    }

    private JsonNode auditMetadata(long id) throws Exception {
        List<JsonNode> entries = new ArrayList<>();
        call("GET", AUDIT + "?targetType=USER&action=UPDATE&actorId=" + ADMIN, admin, null, 200)
                .path("items").forEach(entries::add);
        return entries.stream().filter(item -> item.path("targetId").asLong() == id).findFirst().orElseThrow()
                .path("metadata");
    }

    private int lastEntries(String type, long id, String action) {
        return jdbc.sql("""
                SELECT COUNT(*) FROM t_operation_log WHERE target_type=:type AND target_id=:id AND action=:action
                """).param("type", type).param("id", id).param("action", action).query(Integer.class).single();
    }

    private int projectCommentCount() {
        return jdbc.sql("SELECT COUNT(*) FROM t_comment WHERE target_type='RD_PROJECT' AND target_id=:id")
                .param("id", PROJECT).query(Integer.class).single();
    }

    private void person(long id, boolean isAdmin, String hash) {
        jdbc.sql("""
                INSERT INTO t_user(id,user_no,display_name,department_id,password_hash,status,is_system_admin,
                    create_time,update_time)
                VALUES (:id,:name,:name,:department,:hash,'ACTIVE',:admin,UTC_TIMESTAMP(),UTC_TIMESTAMP())
                ON DUPLICATE KEY UPDATE password_hash=:hash
                """).param("id", id).param("name", account(id)).param("department", department)
                .param("hash", hash).param("admin", isAdmin).update();
    }

    private static int isolatedPort(String name, int workspace, int defaultPort) {
        assertThat(System.getenv(name)).matches("[1-9][0-9]{0,4}");
        int result = Integer.parseInt(System.getenv(name));
        assertThat(result).isBetween(1024, 65535).isNotIn(workspace, defaultPort);
        return result;
    }

    private Map<String, Object> userData(String name) {
        return new HashMap<>(Map.of("displayName", name, "departmentId", Long.toString(department), "systemAdmin", false));
    }

    private static Map<String, Object> comment() {
        return Map.of("clientRequestId", UUID.randomUUID().toString(),
                "body", List.of(Map.of("type", "text", "text", "审核幂等验收")));
    }

    private static String account(long id) {
        return "security-audit-" + id;
    }

    private String login(long id) throws Exception {
        return call("POST", "/auth/login", null, Map.of("userNo", account(id), "password", password), 200)
                .path("accessToken").textValue();
    }

    private JsonNode call(String method, String path, String token, Object payload, int status) throws Exception {
        var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/api" + path))
                .timeout(Duration.ofSeconds(10)).header("Content-Type", "application/json");
        if (token != null) request.header("Authorization", "Bearer " + token);
        request.method(method, payload == null ? HttpRequest.BodyPublishers.noBody()
                : HttpRequest.BodyPublishers.ofString(json.writeValueAsString(payload)));
        var response = http.send(request.build(), HttpResponse.BodyHandlers.ofString());
        assertThat(response.statusCode()).as("%s %s", method, path).isEqualTo(status);
        return json.readTree(response.body()).path("data");
    }
}
