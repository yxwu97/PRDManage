package com.prdmanage.module.presales;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@EnabledIfEnvironmentVariable(named = "PRD_PRESALES_IT", matches = "true")
class SupportScopeIntegrationTest {
    @LocalServerPort int port;
    @Autowired JdbcClient jdbc;
    @Autowired ObjectMapper json;
    private final HttpClient http = HttpClient.newHttpClient();
    private String token;
    private static final String BASE = "/presales-supports";

    private String send(String path, Object body, int expected) throws Exception {
        var builder = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/api" + path));
        if (token != null) builder.header("Authorization", "Bearer " + token);
        if (body != null) builder.header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofByteArray(json.writeValueAsBytes(body)));
        var result = http.send(builder.build(), HttpResponse.BodyHandlers.ofString());
        assertThat(result.statusCode()).as(path).isEqualTo(expected);
        return result.body();
    }

    private JsonNode data(String path, Object body) throws Exception {
        return json.readTree(send(path, body, 200)).path("data");
    }

    private JsonNode legacy(String userId, String flow, String title) throws Exception {
        String number = "LEGACY-" + UUID.randomUUID();
        jdbc.sql("""
                INSERT INTO t_presales_support(workflow_type,support_no,title,status,proposed_by,proposed_on,
                      requirement_html,create_time,update_time)
                VALUES (?,?,?,'UNASSIGNED',?,CURRENT_DATE,'<p>legacy</p>',UTC_TIMESTAMP(3),UTC_TIMESTAMP(3))
                """).params(flow, number, title, userId).update();
        String id = jdbc.sql("SELECT id FROM t_presales_support WHERE support_no=?").param(number).query(String.class).single();
        var item = data(BASE + "/" + id + "?workflowType=" + flow, null);
        assertThat(item.path("hasOaSource").isBoolean()).isTrue();
        assertThat(item.path("hasOaSource").booleanValue()).isFalse();
        return item;
    }

    private Map<String,String> key(JsonNode row) {
        return Map.of("id", row.path("id").asText(), "version", row.path("version").asText());
    }

    @Test
    void enforcesWorkflowAcrossPagingExportsAndAtomicBatch() throws Exception {
        assertThat(jdbc.sql("SELECT DATABASE()").query(String.class).single()).isEqualTo("prdmanage_presales_it");
        String tag = "scope" + UUID.randomUUID().toString().substring(0, 8);
        String password = UUID.randomUUID().toString();
        jdbc.sql("""
                INSERT INTO t_user(user_no,display_name,department_id,password_hash,status,is_system_admin,create_time,update_time)
                SELECT ?,?,id,?,'ACTIVE',TRUE,UTC_TIMESTAMP(3),UTC_TIMESTAMP(3) FROM t_department WHERE dept_no='ROOT'
                """).params(tag, tag, new BCryptPasswordEncoder().encode(password)).update();
        token = data("/auth/login", Map.of("userNo", tag, "password", password)).path("accessToken").asText();
        String query = "?workflowType=COM04";
        String userId = jdbc.sql("SELECT id FROM t_user WHERE user_no=?").param(tag).query(String.class).single();
        for (var workflow : PresalesTypes.Workflow.values()) {
            String scoped = "?workflowType=" + workflow;
            var rejected = send(BASE + scoped, Map.of("title", "Lifecycle " + workflow, "requirementHtml", "<p>service</p>",
                    "hasOaSource", false, "source", "OA"), 409);
            assertThat(rejected).contains("OA_SOURCE_READ_ONLY");
            var item = legacy(userId, workflow.name(), "Lifecycle " + workflow);
            String route = BASE + "/" + item.path("id").asText();
            assertThat(data(route + "/workflow-type", null).asText()).isEqualTo(workflow.name());
            for (String action : List.of("ASSIGN", "RESOLVE", "RETURN", "RESOLVE", "CLOSE")) {
                var fields = new java.util.HashMap<String, Object>();
                fields.put("version", item.get("version").asText());
                fields.put("action", action);
                switch (action) {
                    case "ASSIGN" -> fields.put("participants", List.of(Map.of("role", "OWNER", "userId", userId)));
                    case "RESOLVE" -> fields.put("solutionHtml", "<p>done</p>");
                    case "RETURN" -> fields.put("reason", "verify");
                }
                item = data(route + "/transitions" + scoped, fields);
                assertThat(item.path("workflowType").asText()).isEqualTo(workflow.name());
            }
            assertThat(item.path("status").asText()).isEqualTo("CLOSED");
        }
        var first = legacy(userId, "COM04", tag + "-A");
        var second = legacy(userId, "COM04", tag + "-B");
        for (int i = 1; i <= 9; i++) legacy(userId, "COM04", tag + "-extra-" + i);
        assertThat(send(BASE, Map.of("title", tag + "-C", "requirementHtml", "<p>old</p>"), 409))
                .contains("OA_SOURCE_READ_ONLY");
        var old = legacy(userId, "SER01", tag + "-C");
        var page = data(BASE + query + "&q=" + tag + "&pageSize=10", null).path("items");
        assertThat(page).allMatch(row -> row.path("hasOaSource").isBoolean() && !row.path("hasOaSource").asBoolean());
        assertThat(first.path("workflowType").asText()).isEqualTo("COM04");
        assertThat(data(BASE + query + "&q=" + tag + "&pageSize=10", null).path("total").asInt()).isEqualTo(11);
        assertThat(data(BASE + query + "&q=" + tag + "&pageNum=2", null).path("items").size()).isOne();
        assertThat(data(BASE + "?q=" + tag, null).path("total").asInt()).isOne();
        send(BASE + "/" + old.get("id").asText() + query, null, 404);
        send(BASE + "?workflowType=BSCM04", null, 422);
        var csv = send(BASE + "/exports", Map.of("filters", Map.of("workflowType", "COM04", "q", tag),
                "format", "CSV", "scope", "FILTERED_ALL"), 200);
        assertThat(csv).contains(tag + "-A", tag + "-B", tag + "-extra-9").doesNotContain(tag + "-C");
        String batch = BASE + "/batch-status" + query;
        for (var other : List.of(key(old), key(first), Map.of("id", key(second).get("id"), "version", "99"))) {
            int expected = other.equals(key(old)) ? 404 : other.equals(key(first)) ? 422 : 409;
            send(batch, Map.of("items", List.of(key(first), other), "targetStatus", "RESOLVED",
                    "completionDateMode", "TODAY"), expected);
            assertThat(data(BASE + "/" + key(first).get("id") + query, null).get("status").asText()).isEqualTo("UNASSIGNED");
        }
        var result = data(batch, Map.of("items", List.of(key(first), key(second)),
                "targetStatus", "RESOLVED", "completionDateMode", "TODAY"));
        assertThat(result.path("changedCount").asInt()).isEqualTo(2);
    }
}
