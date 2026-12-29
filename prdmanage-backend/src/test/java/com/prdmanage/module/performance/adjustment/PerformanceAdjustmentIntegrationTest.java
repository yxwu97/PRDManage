package com.prdmanage.module.performance.adjustment;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.prdmanage.common.BusinessClock;
import java.math.BigDecimal;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.StreamSupport;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

@EnabledIfEnvironmentVariable(named = "PRD_PERFORMANCE_IT", matches = "true")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@DirtiesContext
class PerformanceAdjustmentIntegrationTest {

    private static final String SCHEMA = "prdmanage_performance_it";
    private static final String API = "/api/performance-adjustments";
    private static final String MODULE = "PERFORMANCE_ADJUSTMENT";
    private static final String NOTE = "绩效调整接口验收";
    private static final LocalDate TODAY = LocalDate.of(2026, 11, 15);

    private static final long ADMIN = 9_201_101;
    private static final long ENGINEER = 9_201_102;
    private static final long EDITOR = 9_201_103;
    private static final long EXTERNAL = 9_201_104;
    private static final long DEPT_A = 9_201_111;
    private static final long DEPT_B = 9_201_112;
    private static final long EDITOR_ROLE = 9_201_121;
    private static final long COMMENTER_ROLE = 9_201_122;
    private static final long MULTI_OWNER = 9_007_199_254_751_131L;
    private static final long FUTURE_ACTUAL = 9_007_199_254_751_132L;
    private static final long SUPPORT = 9_201_141;
    private static final long PROJECT = 9_201_142;
    private static final long PAGE_BUSINESS = 9_202_000;
    private static final String PAGE_QUERY = "ADJ-IT-92020";

    @Autowired JdbcTemplate jdbc;
    @Autowired ObjectMapper json;
    @LocalServerPort int port;

    private final HttpClient client = HttpClient.newHttpClient();
    private boolean fixtureStarted;
    private String administrator;
    private String engineer;
    private String editor;
    private String commenter;

    @DynamicPropertySource
    static void verifyIsolation(DynamicPropertyRegistry registry) {
        assertThat(System.getenv("PRD_DB_NAME")).isEqualTo(SCHEMA);
        int mysql = isolatedPort("PRD_DB_PORT", 3306, 13327);
        int redis = isolatedPort("PRD_REDIS_PORT", 6379, 16327);
        registry.add("spring.datasource.url", () -> "jdbc:mysql://127.0.0.1:" + mysql + "/" + SCHEMA
                + "?connectionTimeZone=UTC&forceConnectionTimeZoneToSession=true");
        registry.add("spring.data.redis.host", () -> "127.0.0.1");
        registry.add("spring.data.redis.port", () -> redis);
        String prefix = "performance-adjustment-it:" + UUID.randomUUID() + ":";
        registry.add("prdmanage.redis-prefix", () -> prefix);
        String files = System.getenv("PRD_FILES_ROOT");
        assertThat(files).isNotBlank();
        assertThat(Path.of(files)).isAbsolute().isDirectory();
        registry.add("prdmanage.files.root", () -> files);
        registry.add("prdmanage.files.cleanup-interval", () -> "PT24H");
    }

    private static int isolatedPort(String variable, int standardPort, int workspacePort) {
        String value = System.getenv(variable);
        assertThat(value).matches("[1-9][0-9]{0,4}");
        int port = Integer.parseInt(value);
        assertThat(port).isBetween(1024, 65535).isNotIn(standardPort, workspacePort);
        return port;
    }

    @BeforeAll
    void prepare() throws Exception {
        assertThat(jdbc.queryForObject("SELECT DATABASE()", String.class)).isEqualTo(SCHEMA);
        for (var table : List.of("t_performance_adjustment", "t_issue", "t_rd_project", "t_presales_support")) {
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM " + table, Integer.class)).isZero();
        }
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM t_user WHERE id BETWEEN ? AND ?",
                Integer.class, ADMIN, EXTERNAL)).isZero();
        fixtureStarted = true;
        String password = UUID.randomUUID().toString();
        createPeople(new BCryptPasswordEncoder().encode(password));
        createBusinessObjects();
        administrator = login("adjustment-it-admin", password);
        engineer = login("adjustment-it-engineer", password);
        editor = login("adjustment-it-editor", password);
        commenter = login("adjustment-it-external", password);
    }

    @Test
    void managesFourTypesAndRecordsSuccessfulWritesInTheAuditLog() throws Exception {
        assertOptions();
        var issue = create(administrator, "2026-11", "ISSUE", MULTI_OWNER, EXTERNAL, "2.0");
        assertThat(issue.path("userId").textValue()).isEqualTo(Long.toString(EXTERNAL));
        assertThat(issue.path("businessId").textValue()).isEqualTo(Long.toString(MULTI_OWNER));
        assertThat(issue.path("assessmentMonth").textValue()).isEqualTo("202611");
        assertThat(issue.path("adjustedOn").textValue()).isEqualTo(TODAY.toString());
        assertThat(issue.path("adjustedBy").textValue()).isEqualTo(Long.toString(ADMIN));
        assertThat(issue.path("version").textValue()).isEqualTo("0");
        assertAmount(issue, "performanceDeduction", "-1.0");

        var support = create(administrator, "202611", "PRESALES_SUPPORT", SUPPORT, ENGINEER, "-3.5");
        assertAmount(support, "scoreAfterAdjustment", "-3.5");
        var project = create(administrator, "202611", "RD_PROJECT", PROJECT, EXTERNAL, "4.5");
        assertAmount(project, "scoreAfterAdjustment", "4.5");
        var other = create(administrator, "202611", "OTHER", null, ENGINEER, "0.5");
        assertThat(other.path("businessId").isNull()).isTrue();
        assertAmount(other, "scoreAfterAdjustment", "0.5");

        var list = data("GET", API + "?assessmentMonth=2026-11&q=" + percentEncode(NOTE), administrator, null, 200);
        assertThat(list.path("total").asInt()).isEqualTo(4);
        for (var row : List.of(issue, support, project, other)) {
            assertThat(data("GET", path(row), administrator, null, 200)).isEqualTo(row);
            assertAudit(row, "CREATE");
        }
        exerciseEditAndDelete(issue);
    }

    @Test
    void singleIssueDeductionsMatchMonthlyAssessmentAndChangesUpdateScores() throws Exception {
        var october = create(administrator, "202610", "ISSUE", MULTI_OWNER, ENGINEER, "2.0");
        assertAmount(october, "performanceDeduction", "-0.5");
        assertAmount(october, "scoreAfterAdjustment", "1.5");
        var november = create(administrator, "202611", "ISSUE", MULTI_OWNER, ENGINEER, "3.0");
        assertAmount(november, "performanceDeduction", "-1.0");
        assertAmount(november, "scoreAfterAdjustment", "2.0");
        var prefilled = create(administrator, "202611", "ISSUE", FUTURE_ACTUAL, ENGINEER, "0.5");
        assertAmount(prefilled, "performanceDeduction", "0.0");
        assertAmount(prefilled, "scoreAfterAdjustment", "0.5");
        var future = create(administrator, "202612", "ISSUE", MULTI_OWNER, ENGINEER, "1.0");
        assertAmount(future, "performanceDeduction", "0.0");
        assertAmount(future, "scoreAfterAdjustment", "1.0");

        var detail = data("GET", "/api/performance/users/" + ENGINEER + "/score-detail?month=2026-11",
                administrator, null, 200);
        assertThat(detail.path("penalties")).hasSize(1);
        assertThat(detail.path("penalties").get(0).path("id").asText()).isEqualTo(Long.toString(MULTI_OWNER));
        assertAmount(detail.path("penalties").get(0), "deduction", "1.0");
        assertPerformance("3.5", "32.5");

        var updated = data("POST", path(november), administrator,
                write("202611", "ISSUE", MULTI_OWNER, ENGINEER, "-3.5", "0"), 200);
        assertAmount(updated, "scoreAfterAdjustment", "-4.5");
        assertPerformance("-3.0", "26.0");
        data("DELETE", versionedPath(updated), administrator, null, 200);
        assertPerformance("0.5", "29.5");
    }

    @Test
    void enforcesReadOnlyDefaultsAndBothDepartmentScopeEndpoints() throws Exception {
        var internal = create(administrator, "202611", "OTHER", null, ENGINEER, "2.0");
        var external = create(administrator, "202611", "OTHER", null, EXTERNAL, "1.0");
        assertThat(data("GET", API, engineer, null, 200).path("total").asInt()).isEqualTo(2);
        data("GET", path(internal), engineer, null, 200);
        var change = write("202611", "OTHER", null, ENGINEER, "1.0", "0");
        assertError("POST", API, engineer, change, 403, "OPERATION_FORBIDDEN");
        assertError("POST", path(internal), engineer, change, 403, "OPERATION_FORBIDDEN");
        assertError("DELETE", versionedPath(internal), engineer, null, 403, "OPERATION_FORBIDDEN");

        assertThat(data("GET", API, editor, null, 200).path("total").asInt()).isOne();
        var outside = write("202611", "OTHER", null, EXTERNAL, "1.0", "0");
        assertError("POST", API, editor, outside, 403, "OPERATION_FORBIDDEN");
        assertError("POST", path(internal), editor, outside, 403, "OPERATION_FORBIDDEN");
        assertError("GET", path(external), editor, null, 404, "RESOURCE_NOT_FOUND");
        assertError("POST", path(external), editor, change, 404, "RESOURCE_NOT_FOUND");
        assertError("DELETE", versionedPath(external), editor, null, 404, "RESOURCE_NOT_FOUND");
        assertThat(data("GET", path(internal), administrator, null, 200)).isEqualTo(internal);
        assertAudit(internal, "CREATE");
        assertAudit(external, "CREATE");
    }

    @Test
    void hidesUnreadableBusinessNamesInTheListSearchAndAssessmentDetail() throws Exception {
        var record = create(administrator, "202611", "PRESALES_SUPPORT", SUPPORT, ENGINEER, "-3.0");
        assertThat(record.path("businessReadable").asBoolean()).isTrue();
        var masked = data("GET", path(record), editor, null, 200);
        assertMasked(masked);
        var list = data("GET", API, editor, null, 200);
        assertMasked(list.path("items").get(0));
        var matches = data("GET", API + "?q=" + percentEncode("绩效验收售前标题"), editor, null, 200);
        assertThat(matches.path("total").asInt()).isZero();
        var options = data("GET", API + "/business-options?moduleType=PRESALES_SUPPORT", editor, null, 200);
        assertThat(options.path("total").asInt()).isZero();

        var detail = data("GET", "/api/performance/users/" + ENGINEER + "/score-detail?month=2026-11",
                editor, null, 200);
        assertThat(detail.path("adjustmentsVisible").asBoolean()).isTrue();
        assertThat(detail.path("adjustments")).hasSize(1);
        assertMasked(detail.path("adjustments").get(0));
        data("DELETE", versionedPath(record), editor, null, 200);
        assertError("GET", path(record), administrator, null, 404, "RESOURCE_NOT_FOUND");
    }

    @Test
    void enforcesTupleUniquenessAndAllowsAnAuthorizedCorrection() throws Exception {
        var issue = create(administrator, "202611", "ISSUE", MULTI_OWNER, ENGINEER, "2.0");
        assertDuplicate("POST", API, write("2026-11", "ISSUE", MULTI_OWNER, ENGINEER, "5.0", null));
        create(administrator, "202611", "OTHER", null, EXTERNAL, "1.0");
        assertDuplicate("POST", API, write("2026-11", "OTHER", null, EXTERNAL, "2.0", null));

        var corrected = data("POST", path(issue), administrator,
                write("202610", "RD_PROJECT", PROJECT, EXTERNAL, "2.5", "0"), 200);
        assertThat(corrected.path("version").asText()).isEqualTo("1");
        assertThat(corrected.path("assessmentMonth").asText()).isEqualTo("202610");
        assertThat(corrected.path("moduleType").asText()).isEqualTo("RD_PROJECT");
        assertThat(corrected.path("businessId").textValue()).isEqualTo(Long.toString(PROJECT));
        assertThat(corrected.path("userId").textValue()).isEqualTo(Long.toString(EXTERNAL));
        assertDuplicate("POST", path(issue), write("202611", "OTHER", null, EXTERNAL, "4.0", "1"));
        assertThat(data("GET", path(issue), administrator, null, 200)).isEqualTo(corrected);
    }

    @Test
    void returnsWholeMonthTotalsOnBothPages() throws Exception {
        try {
            for (int i = 0; i < 12; i++) {
                long id = PAGE_BUSINESS + i;
                issue(id, "2026-11-01", "2026-11-02", "2026-11-04");
                create(administrator, "202611", "ISSUE", id, ENGINEER, i == 0 ? "-0.5" : "1.5");
            }
            var endpoint = API + "/user-month?assessmentMonth=2026-11&userId=" + ENGINEER + "&pageSize=10&pageNum=";
            var first = data("GET", endpoint + "1", editor, null, 200);
            var second = data("GET", endpoint + "2", editor, null, 200);
            for (var result : List.of(first, second)) {
                assertAmount(result, "totalAdjustmentScore", "16.0");
                assertThat(result.path("totalCount").intValue()).isEqualTo(12);
                assertThat(result.path("page").path("total").intValue()).isEqualTo(12);
            }
            assertThat(first.path("page").path("items")).hasSize(10);
            assertThat(second.path("page").path("items")).hasSize(2);
        } finally {
            clearCandidateFixtures();
        }
    }

    @Test
    void historicalTotalsIncludeAllPeopleWhileCurrentMonthAndLookupRespectRecipientScope() throws Exception {
        var internal = create(administrator, "202611", "ISSUE", MULTI_OWNER, ENGINEER, "1.5");
        create(administrator, "202610", "ISSUE", MULTI_OWNER, ENGINEER, "-0.5");
        create(administrator, "202611", "ISSUE", MULTI_OWNER, EXTERNAL, "2.5");
        var history = API + "/business-history?moduleType=ISSUE&businessId=" + MULTI_OWNER;
        var historical = history + "&mode=HISTORICAL";
        var broad = data("GET", historical, administrator, null, 200);
        assertThat(broad.path("mode").textValue()).isEqualTo("HISTORICAL");
        assertThat(broad.path("items")).hasSize(3);
        assertThat(broad.path("hiddenCount").intValue()).isZero();
        var filtered = data("GET", historical, editor, null, 200);
        assertAmount(filtered, "totalScore", "3.5");
        assertThat(filtered.path("totalCount").intValue()).isEqualTo(3);
        assertThat(filtered.path("hiddenCount").intValue()).isOne();
        assertThat(filtered.path("items")).hasSize(2).allSatisfy(row ->
                assertThat(row.path("userId").textValue()).isEqualTo(Long.toString(ENGINEER)));
        assertError("GET", historical + "&userId=" + EXTERNAL, editor, null, 422, "VALIDATION_FAILED");
        assertError("GET", historical + "&assessmentMonth=202611", editor, null, 422, "VALIDATION_FAILED");

        var current = history + "&mode=CURRENT_MONTH&assessmentMonth=202611&userId=";
        var month = data("GET", current + ENGINEER, editor, null, 200);
        assertThat(month.path("mode").textValue()).isEqualTo("CURRENT_MONTH");
        assertAmount(month, "totalScore", "1.5");
        assertThat(month.path("hiddenCount").intValue()).isZero();
        var lightweight = ((ObjectNode) internal).deepCopy();
        assertThat(lightweight.remove("attachments")).isEmpty();
        assertThat(month.path("items").get(0)).isEqualTo(lightweight);
        assertError("GET", current + EXTERNAL, editor, null, 403, "OPERATION_FORBIDDEN");

        var lookup = API + "/lookup?assessmentMonth=2026-11&moduleType=ISSUE&businessId=" + MULTI_OWNER + "&userId=";
        var match = data("GET", lookup + ENGINEER, editor, null, 200);
        assertThat(match.path("existing")).isEqualTo(internal);
        assertAmount(match, "performanceDeduction", "-1.0");
        assertError("GET", lookup + EXTERNAL, editor, null, 403, "OPERATION_FORBIDDEN");
        assertError("GET", candidatePath("ISSUE", "OVERDUE", EXTERNAL, 1), editor, null, 403, "OPERATION_FORBIDDEN");
        assertError("GET", API + "/user-month?assessmentMonth=202611&userId=" + EXTERNAL,
                editor, null, 403, "OPERATION_FORBIDDEN");
    }

    @Test
    void commentsAndTargetsUseTheAdjustmentRecipientScope() throws Exception {
        var internal = create(administrator, "202611", "OTHER", null, ENGINEER, "2.0");
        var outside = create(administrator, "202611", "OTHER", null, EXTERNAL, "1.0");
        String comments = path(internal) + "/comments";
        var publish = comment(null, ADMIN);
        var first = data("POST", comments, editor, publish, 200);
        assertThat(data("POST", comments, editor, publish, 200).path("id")).isEqualTo(first.path("id"));
        var reply = data("POST", comments, administrator, comment(first.path("id").asText(), EDITOR), 200);
        var anchor = data("GET", comments + "/" + reply.path("id").asText() + "/anchor", editor, null, 200);
        assertThat(anchor.path("comment").path("id")).isEqualTo(reply.path("id"));
        assertThat(anchor.path("ancestors").get(0).path("id")).isEqualTo(first.path("id"));
        assertThat(data("GET", "/api/inbox", editor, null, 200).path("items")).anySatisfy(message -> {
            assertThat(message.path("targetType").asText()).isEqualTo(MODULE);
            assertThat(message.path("targetId")).isEqualTo(internal.path("id"));
            assertThat(message.path("commentId")).isEqualTo(reply.path("id"));
        });
        assertError("GET", comments, commenter, null, 404, "RESOURCE_NOT_FOUND");
        assertError("GET", path(outside) + "/comments", editor, null, 404, "RESOURCE_NOT_FOUND");
        assertError("DELETE", versionedPath(internal), administrator, null, 409, "DEPENDENCY_EXISTS");
        assertCollaborationScopes(internal);
    }

    private void assertCollaborationScopes(JsonNode internal) throws Exception {
        String targets = "/api/comment-center/targets?objectType=" + MODULE;
        var visible = data("GET", targets, editor, null, 200);
        assertThat(visible.path("total").asInt()).isOne();
        var candidate = visible.path("items").get(0);
        assertThat(candidate.path("name").asText()).isEqualTo("2026-11 · adjustment-it-engineer");
        assertThat(candidate.path("number")).isEqualTo(internal.path("id"));
        assertThat(candidate.path("detailPath").asText()).isEqualTo(path(internal).substring(4));
        assertThat(data("GET", targets, commenter, null, 200).path("total").asInt()).isZero();
        assertError("GET", targets + "&purpose=DOCUMENT", administrator, null, 422, "VALIDATION_FAILED");
        var documentTargets = data("GET", "/api/comment-center/targets?purpose=DOCUMENT", administrator, null, 200);
        assertThat(documentTargets.path("items")).noneSatisfy(item ->
                assertThat(item.path("targetType").asText()).isEqualTo(MODULE));
        var document = Map.of("targetType", MODULE, "targetId", internal.path("id").asText(), "name", "不可绑定",
                "categoryItemId", "1", "versionNo", "1", "fileId", "1", "clientRequestId", UUID.randomUUID().toString());
        assertError("POST", "/api/documents", administrator, document, 422, "VALIDATION_FAILED");
        var batch = data("POST", "/api/documents/batch", administrator, Map.of("items", List.of(document)), 200);
        assertThat(batch.path("items").get(0).path("error").path("errorCode").asText()).isEqualTo("VALIDATION_FAILED");

        jdbc.update("UPDATE t_role_data_scope SET scope_code='SELF' WHERE role_id=? AND module_code=?", EDITOR_ROLE, MODULE);
        try {
            var own = create(administrator, "202611", "OTHER", null, EDITOR, "1.0");
            assertThat(data("GET", targets, editor, null, 200).path("items").get(0).path("targetId"))
                    .isEqualTo(own.path("id"));
            data("GET", path(own) + "/comments", editor, null, 200);
            assertError("GET", path(internal) + "/comments", editor, null, 404, "RESOURCE_NOT_FOUND");
        } finally {
            jdbc.update("UPDATE t_role_data_scope SET scope_code='DEPT_ONLY' WHERE role_id=? AND module_code=?",
                    EDITOR_ROLE, MODULE);
        }
    }

    private static Map<String, Object> comment(String parent, long mentioned) {
        var body = new HashMap<String, Object>(Map.of("clientRequestId", UUID.randomUUID().toString(), "body",
                List.of(Map.of("type", "text", "text", "绩效调整讨论"),
                        Map.of("type", "mention", "userId", Long.toString(mentioned)))));
        if (parent != null) body.put("parentId", parent);
        return body;
    }

    @Test
    void attachmentsAreVersionedWithTheRecordAndUnboundOnDelete() throws Exception {
        String owned = upload(administrator, "说明.pdf");
        String removable = upload(administrator, "可移除.pdf");
        String other = upload(commenter, "外部.pdf");
        var input = write("202611", "OTHER", null, ENGINEER, "2.0", null);
        input.put("attachmentFileIds", List.of(owned));
        var created = data("POST", API, administrator, input, 200);
        assertAttachment(created, owned);
        assertThat(content(editor, owned)).isEqualTo(200);
        assertThat(content(commenter, owned)).isEqualTo(404);
        assertThat(content(administrator, other)).isEqualTo(404);
        assertOutsideBoundAttachment(removable);
        var endpoint = API + "/lookup?assessmentMonth=202611&moduleType=OTHER&userId=" + ENGINEER;
        var snapshot = data("GET", endpoint, editor, null, 200).path("existing");
        assertThat(snapshot).isEqualTo(created);

        var change = write("202611", "OTHER", null, ENGINEER, "3.0", "0");
        change.put("attachmentFileIds", List.of(owned, other));
        assertError("POST", path(created), administrator, change, 422, "INVALID_FILE_BINDING");
        assertThat(data("GET", path(created), administrator, null, 200)).isEqualTo(snapshot);
        change.remove("attachmentFileIds");
        var updated = data("POST", path(created), administrator, change, 200);
        assertAttachment(updated, owned);
        change.put("attachmentFileIds", List.of(removable));
        assertError("POST", path(created), administrator, change, 409, "VERSION_CONFLICT");
        assertAttachment(data("GET", path(created), administrator, null, 200), owned);
        data("DELETE", versionedPath(updated), administrator, null, 200);
        assertThat(content(administrator, owned)).isEqualTo(404);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM t_performance_adjustment_attachment WHERE file_id=?",
                Integer.class, Long.parseLong(owned))).isZero();
    }

    private void assertOutsideBoundAttachment(String fileId) throws Exception {
        var input = write("202611", "OTHER", null, EXTERNAL, "1.0", null);
        input.put("attachmentFileIds", List.of(fileId));
        var created = data("POST", API, administrator, input, 200);
        assertAttachment(created, fileId);
        assertThat(content(editor, fileId)).isEqualTo(404);
        input.put("version", created.path("version").asText());
        input.put("attachmentFileIds", List.of());
        var updated = data("POST", path(created), administrator, input, 200);
        assertThat(updated.path("attachments")).isEmpty();
        assertThat(content(administrator, fileId)).isEqualTo(404);
    }

    private static void assertAttachment(JsonNode detail, String id) {
        assertThat(detail.path("attachments")).hasSize(1);
        var attachment = detail.path("attachments").get(0);
        assertThat(attachment.path("fileId").asText()).isEqualTo(id);
        assertThat(attachment.path("mediaType").asText()).isEqualTo("application/pdf");
        assertThat(attachment.path("purpose").asText()).isEqualTo("PERF_ADJUSTMENT_ATTACHMENT");
    }

    private String upload(String token, String name) throws Exception {
        String boundary = "adjustment-it-" + UUID.randomUUID();
        String body = "--" + boundary + "\r\nContent-Disposition: form-data; name=\"uploadPurpose\"\r\n\r\n"
                + "PERF_ADJUSTMENT_ATTACHMENT\r\n--" + boundary + "\r\n"
                + "Content-Disposition: form-data; name=\"file\"; filename=\"" + name + "\"\r\n"
                + "Content-Type: application/octet-stream\r\n\r\n%PDF-1.4\n%%EOF\r\n--" + boundary + "--\r\n";
        var upload = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/api/files/uploads"))
                .header("Authorization", "Bearer " + token).header("Content-Type", "multipart/form-data; boundary=" + boundary)
                .POST(HttpRequest.BodyPublishers.ofString(body)).build();
        var response = client.send(upload, HttpResponse.BodyHandlers.ofByteArray());
        assertThat(response.statusCode()).isEqualTo(200);
        return json.readTree(response.body()).path("data").path("fileId").asText();
    }

    private int content(String token, String file) throws Exception {
        var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/api/files/" + file + "/content"))
                .header("Authorization", "Bearer " + token).build();
        return client.send(request, HttpResponse.BodyHandlers.discarding()).statusCode();
    }

    @ParameterizedTest
    @ValueSource(strings = {"ISSUE", "PRESALES_SUPPORT", "RD_PROJECT"})
    void pagesRelatedCandidatesAndDisplaysBothAdjustmentScopes(String module) throws Exception {
        try {
            for (int i = 0; i < 11; i++) seedCandidate(module, PAGE_BUSINESS + i);
            boolean support = module.equals("PRESALES_SUPPORT");
            if (support) {
                // Keep the last page's row manual, the other ten have a matching OA source.
                jdbc.update("""
                        INSERT INTO t_presales_oa_source(support_id,workflow_type,danh,raw_rows,synced_at,
                            content_hash,applied_values,mapping_values)
                        SELECT id,workflow_type,support_no,JSON_ARRAY(),UTC_TIMESTAMP(3),SHA2(support_no,256),
                            JSON_OBJECT(),JSON_OBJECT('expectedState','VALUE','expectedDate',expected_completion_date)
                        FROM t_presales_support WHERE id BETWEEN ? AND ?
                        """, PAGE_BUSINESS+1, PAGE_BUSINESS+10);
            }
            long recipient = module.equals("RD_PROJECT") ? EXTERNAL : ENGINEER;
            var current = create(administrator, "202611", module, PAGE_BUSINESS, recipient, "1.5");
            create(administrator, "202610", module, PAGE_BUSINESS, recipient, "-0.5");
            var first = data("GET", candidatePath(module, "OVERDUE", recipient, 1), administrator, null, 200);
            var second = data("GET", candidatePath(module, "COMPLETED", recipient, 2), administrator, null, 200);
            assertThat(first.path("total").intValue()).isEqualTo(support ? 10 : 11);
            assertThat(first.path("items")).hasSize(10);
            if (support) {
                first.path("items").forEach(row -> assertThat(row.path("expectedCompletionDate").asText()).isEqualTo("2026-11-02"));
                assertThat(second.path("items").get(0).path("expectedCompletionDate").isNull()).isTrue();
                var list = data("GET", "/api/presales-supports?workflowType=SER01&q=" + PAGE_QUERY
                        + "&expectedFrom=2026-11-02&expectedTo=2026-11-02", administrator, null, 200);
                assertThat(list.path("total").intValue()).isEqualTo(10);
                list.path("items").forEach(row -> assertThat(row.path("expectedCompletionDate").asText()).isEqualTo("2026-11-02"));
            }
            assertThat(second.path("total").intValue()).isEqualTo(11);
            assertThat(second.path("items")).hasSize(1);
            var tail = second.path("items").get(0);
            assertThat(tail.path("businessId").textValue()).isEqualTo(Long.toString(PAGE_BUSINESS));
            assertThat(tail.path("ownerNames").get(0).asText()).isEqualTo("adjustment-it-engineer");
            assertThat(tail.path("actualCompletionDate").asText()).isEqualTo("2026-11-04");
            assertThat(tail.path("historicalAdjustmentCount").intValue()).isEqualTo(2);
            assertThat(tail.path("currentMonthAdjustmentId").textValue()).isEqualTo(current.path("id").textValue());
            assertAmount(tail, "historicalAdjustmentScore", "1.0");
            assertAmount(tail, "currentMonthAdjustmentScore", "1.5");
            assertAmount(tail, "performanceDeduction", module.equals("ISSUE") ? "-1.0" : "0.0");
            if (!module.equals("ISSUE")) {
                var all = data("GET", candidatePath(module, "ALL", recipient, 2), administrator, null, 200);
                assertThat(all.path("items")).isEqualTo(second.path("items"));
            }
        } finally {
            clearCandidateFixtures();
        }
    }

    private void assertDuplicate(String method, String endpoint, Map<String, Object> payload) throws Exception {
        assertError(method, endpoint, administrator, payload, 409, "DUPLICATE_PERFORMANCE_ADJUSTMENT");
    }

    private static String candidatePath(String module, String category, long user, int page) {
        return API + "/wizard-candidates?assessmentMonth=202611&moduleType=" + module + "&category=" + category
                + "&userId=" + user + "&q=" + PAGE_QUERY + "&pageSize=10&pageNum=" + page;
    }

    private static void assertMasked(JsonNode record) {
        assertThat(record.path("businessReadable").asBoolean()).isFalse();
        assertThat(record.path("businessName").isNull()).isTrue();
        assertThat(record.path("businessNo").textValue()).isEqualTo("ADJ-IT-SUPPORT");
    }

    private void assertOptions() throws Exception {
        var multiple = option("ISSUE", MULTI_OWNER);
        assertThat(multiple.path("businessId").textValue()).isEqualTo(Long.toString(MULTI_OWNER));
        assertThat(ownerIds(multiple)).containsExactlyInAnyOrder(Long.toString(ENGINEER), Long.toString(EXTERNAL));
        assertThat(ownerIds(option("ISSUE", FUTURE_ACTUAL))).containsExactly(Long.toString(ENGINEER));
        assertThat(ownerIds(option("PRESALES_SUPPORT", SUPPORT))).containsExactly(Long.toString(ENGINEER));
        var project = option("RD_PROJECT", PROJECT);
        assertThat(project.path("managerId").textValue()).isEqualTo(Long.toString(ENGINEER));
        assertThat(ownerIds(project)).containsExactly(Long.toString(ENGINEER), Long.toString(EXTERNAL));
    }

    private JsonNode option(String type, long businessId) throws Exception {
        var options = data("GET", API + "/business-options?moduleType=" + type + "&businessId=" + businessId,
                administrator, null, 200);
        assertThat(options.path("total").asInt()).isOne();
        return options.path("items").get(0);
    }

    private static List<String> ownerIds(JsonNode option) {
        return StreamSupport.stream(option.path("owners").spliterator(), false)
                .map(owner -> owner.path("userId").textValue()).toList();
    }

    private void exerciseEditAndDelete(JsonNode issue) throws Exception {
        var change = write("202611", "ISSUE", MULTI_OWNER, ENGINEER, "2.5", "0");
        var updated = data("POST", path(issue), administrator, change, 200);
        assertThat(updated.path("version").textValue()).isEqualTo("1");
        assertThat(updated.path("userId").textValue()).isEqualTo(Long.toString(ENGINEER));
        assertAmount(updated, "scoreAfterAdjustment", "1.5");
        assertError("POST", path(issue), administrator, change, 409, "VERSION_CONFLICT");
        assertError("DELETE", versionedPath(issue), administrator, null, 409, "VERSION_CONFLICT");
        data("DELETE", versionedPath(updated), administrator, null, 200);
        assertError("GET", path(issue), administrator, null, 404, "RESOURCE_NOT_FOUND");
        assertAudit(issue, "CREATE", "UPDATE", "DELETE");
    }

    private void assertAudit(JsonNode row, String... actions) {
        assertThat(jdbc.queryForList("""
                SELECT action FROM t_operation_log WHERE target_type=? AND target_id=? AND actor_id=?
                ORDER BY id
                """, String.class, MODULE, row.path("id").asLong(), ADMIN)).containsExactly(actions);
    }

    private void assertPerformance(String adjustment, String finalScore) throws Exception {
        var assessment = data("GET", "/api/performance?month=2026-11&q=adjustment-it-engineer", administrator, null, 200);
        var row = assessment.path("items").get(0);
        assertThat(row.path("userId").asText()).isEqualTo(Long.toString(ENGINEER));
        assertAmount(row, "score", "29.0");
        assertAmount(row, "adjustmentScore", adjustment);
        assertAmount(row, "finalScore", finalScore);
    }

    private static void assertAmount(JsonNode record, String field, String expected) {
        assertThat(record.path(field).isNumber()).as(field).isTrue();
        assertThat(record.path(field).decimalValue()).as(field).isEqualByComparingTo(new BigDecimal(expected));
    }

    private JsonNode create(String token, String month, String type, Long businessId, long person, String score) throws Exception {
        return data("POST", API, token, write(month, type, businessId, person, score, null), 200);
    }

    private static Map<String, Object> write(String month, String type, Long businessId, long person, String score,
                                             String version) {
        var body = new HashMap<String, Object>(Map.of("assessmentMonth", month, "moduleType", type,
                "userId", Long.toString(person), "adjustmentScore", new BigDecimal(score), "description", NOTE));
        if (businessId != null) body.put("businessId", businessId.toString());
        if (version != null) body.put("version", version);
        return body;
    }

    private String login(String userNo, String password) throws Exception {
        return data("POST", "/api/auth/login", null, Map.of("userNo", userNo, "password", password), 200)
                .path("accessToken").textValue();
    }

    private JsonNode data(String method, String path, String token, Map<String, ?> body, int status) throws Exception {
        return call(method, path, token, body, status).path("data");
    }

    private void assertError(String method, String path, String token, Map<String, ?> body, int status, String code)
            throws Exception {
        assertThat(data(method, path, token, body, status).path("errorCode").textValue()).isEqualTo(code);
    }

    private JsonNode call(String method, String path, String token, Map<String, ?> body, int status) throws Exception {
        var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path));
        if (token != null) request.header("Authorization", "Bearer " + token);
        if (body != null) request.header("Content-Type", "application/json");
        var publisher = body == null ? HttpRequest.BodyPublishers.noBody()
                : HttpRequest.BodyPublishers.ofByteArray(json.writeValueAsBytes(body));
        var response = client.send(request.method(method, publisher).build(), HttpResponse.BodyHandlers.ofByteArray());
        assertThat(response.statusCode()).as("%s %s", method, path).isEqualTo(status);
        return json.readTree(response.body());
    }

    private static String path(JsonNode row) {
        return API + "/" + row.path("id").textValue();
    }

    private static String versionedPath(JsonNode row) {
        return path(row) + "?version=" + row.path("version").textValue();
    }

    private static String percentEncode(String value) {
        return java.net.URLEncoder.encode(value, java.nio.charset.StandardCharsets.UTF_8);
    }

    private void createPeople(String hash) {
        department(DEPT_A, "adjustment-it-dept-a");
        department(DEPT_B, "adjustment-it-dept-b");
        user(ADMIN, "adjustment-it-admin", DEPT_A, true, hash);
        user(ENGINEER, "adjustment-it-engineer", DEPT_A, false, hash);
        user(EDITOR, "adjustment-it-editor", DEPT_A, false, hash);
        user(EXTERNAL, "adjustment-it-external", DEPT_B, false, hash);
        jdbc.update("""
                INSERT INTO t_user_role(user_id,role_id,create_time)
                SELECT ?,id,UTC_TIMESTAMP(3) FROM t_role WHERE role_code='RD_ENGINEER'
                """, ENGINEER);
        jdbc.update("""
                INSERT INTO t_role(id,role_code,name,role_source,status,create_time,update_time)
                VALUES (?,'PERFORMANCE_ADJUSTMENT_IT_EDITOR','绩效调整验收编辑','CUSTOM','ACTIVE',UTC_TIMESTAMP(3),UTC_TIMESTAMP(3))
                """, EDITOR_ROLE);
        jdbc.update("INSERT INTO t_user_role(user_id,role_id,create_time) VALUES (?,?,UTC_TIMESTAMP(3))", EDITOR, EDITOR_ROLE);
        jdbc.update("""
                INSERT INTO t_role(id,role_code,name,role_source,status,create_time,update_time)
                VALUES (?,'PERFORMANCE_ADJUSTMENT_IT_COMMENTER','验收评论人员','CUSTOM','ACTIVE',UTC_TIMESTAMP(3),UTC_TIMESTAMP(3))
                """, COMMENTER_ROLE);
        jdbc.update("INSERT INTO t_user_role(user_id,role_id,create_time) VALUES (?,?,UTC_TIMESTAMP(3))", EXTERNAL, COMMENTER_ROLE);
        grant(MODULE, List.of("VIEW", "CREATE", "EDIT", "DELETE"));
        grant("PERFORMANCE", List.of("VIEW"));
        grant("ISSUE", List.of("VIEW"));
        grantActions(EDITOR_ROLE, "COMMENT", List.of("VIEW", "CREATE", "EDIT", "DELETE"));
        grantActions(COMMENTER_ROLE, "COMMENT", List.of("VIEW", "CREATE"));
        jdbc.update("""
                INSERT INTO t_role_data_scope(role_id,module_code,scope_code,create_time,update_time)
                VALUES (?,?,'ALL',UTC_TIMESTAMP(3),UTC_TIMESTAMP(3))
                """, COMMENTER_ROLE, MODULE);
    }

    private void grant(String module, List<String> actions) {
        grantActions(EDITOR_ROLE, module, actions);
        jdbc.update("""
                INSERT INTO t_role_data_scope(role_id,module_code,scope_code,create_time,update_time)
                VALUES (?,?,'DEPT_ONLY',UTC_TIMESTAMP(3),UTC_TIMESTAMP(3))
                """, EDITOR_ROLE, module);
    }

    private void grantActions(long role, String module, List<String> actions) {
        for (String action : actions) {
            jdbc.update("""
                    INSERT INTO t_role_permission(role_id,module_code,permission_kind,permission_code,create_time)
                    VALUES (?,?,'ACTION',?,UTC_TIMESTAMP(3))
                    """, role, module, action);
        }
    }

    private void department(long id, String number) {
        jdbc.update("""
                INSERT INTO t_department(id,parent_id,dept_no,name,status,create_time,update_time)
                SELECT ?,id,?,?,'ACTIVE',UTC_TIMESTAMP(3),UTC_TIMESTAMP(3) FROM t_department WHERE dept_no='ROOT'
                """, id, number, number);
    }

    private void user(long id, String account, long department, boolean admin, String hash) {
        jdbc.update("""
                INSERT INTO t_user(id,user_no,display_name,department_id,status,is_system_admin,password_hash,create_time,update_time)
                VALUES (?,?,?,?,'ACTIVE',?,?,UTC_TIMESTAMP(3),UTC_TIMESTAMP(3))
                """, id, account, account, department, admin, hash);
    }

    private void createBusinessObjects() {
        issue(MULTI_OWNER, "2026-10-12", "2026-10-30", "2026-11-03");
        issue(FUTURE_ACTUAL, "2026-11-05", "2026-11-18", "2026-11-22");
        owner(MULTI_OWNER, EXTERNAL);
        jdbc.update("""
                INSERT INTO t_presales_support(id,support_no,title,status,proposed_by,proposed_on,requirement_html,create_time,update_time)
                VALUES (?,'ADJ-IT-SUPPORT','绩效验收售前标题','IN_PROGRESS',?,'2026-11-01','',UTC_TIMESTAMP(3),UTC_TIMESTAMP(3))
                """, SUPPORT, ENGINEER);
        jdbc.update("""
                INSERT INTO t_presales_support_participant(support_id,role,user_id,create_time)
                VALUES (?,'OWNER',?,UTC_TIMESTAMP(3))
                """, SUPPORT, ENGINEER);
        jdbc.update("""
                INSERT INTO t_rd_project(id,project_no,name,manager_id,project_type,development_type,project_size,status,create_time,update_time)
                VALUES (?,'ADJ-IT-PROJECT','绩效调整验收项目',?,'SOFTWARE','ITERATION','SMALL','IN_PROGRESS',
                        UTC_TIMESTAMP(3),UTC_TIMESTAMP(3))
                """, PROJECT, ENGINEER);
        jdbc.update("""
                INSERT INTO t_rd_project_member(project_id,user_id,create_time,update_time)
                VALUES (?,?,UTC_TIMESTAMP(3),UTC_TIMESTAMP(3))
                """, PROJECT, EXTERNAL);
    }

    private void issue(long id, String proposed, String due, String actual) {
        jdbc.update("""
                INSERT INTO t_issue(id,issue_no,title,type,status,proposed_by,proposed_on,expected_completion_date,
                    actual_completion_date,problem_html,create_time,update_time)
                VALUES (?,?,'绩效调整验收工单','REQUIREMENT','RESOLVED',?,?,?,?,'',UTC_TIMESTAMP(3),UTC_TIMESTAMP(3))
                """, id, "ADJ-IT-" + id, ENGINEER, proposed, due, actual);
        owner(id, ENGINEER);
    }

    private void seedCandidate(String module, long id) {
        switch (module) {
            case "ISSUE" -> issue(id, "2026-11-01", "2026-11-02", "2026-11-04");
            case "PRESALES_SUPPORT" -> seedSupportCandidate(id);
            case "RD_PROJECT" -> seedProjectCandidate(id);
            default -> throw new IllegalArgumentException(module);
        }
    }

    private void seedSupportCandidate(long id) {
        jdbc.update("""
                INSERT INTO t_presales_support(id,support_no,title,status,proposed_by,proposed_on,requirement_html,
                    expected_completion_date,actual_completion_date,create_time,update_time)
                VALUES (?,?,'绩效验收售前候选','RESOLVED',?,'2026-11-01','','2026-11-02','2026-11-04',
                    UTC_TIMESTAMP(3),UTC_TIMESTAMP(3))
                """, id, "ADJ-IT-" + id, ENGINEER);
        jdbc.update("""
                INSERT INTO t_presales_support_participant(support_id,role,user_id,create_time)
                VALUES (?,'OWNER',?,UTC_TIMESTAMP(3))
                """, id, ENGINEER);
    }

    private void seedProjectCandidate(long id) {
        jdbc.update("""
                INSERT INTO t_rd_project(id,project_no,name,manager_id,project_type,development_type,project_size,status,
                    start_date,planned_end_date,actual_end_date,create_time,update_time)
                VALUES (?,?,'绩效验收研发候选',?,'SOFTWARE','ITERATION','SMALL','CLOSED',
                    '2026-11-01','2026-11-02','2026-11-04',UTC_TIMESTAMP(3),UTC_TIMESTAMP(3))
                """, id, "ADJ-IT-" + id, ENGINEER);
        jdbc.update("""
                INSERT INTO t_rd_project_member(project_id,user_id,create_time,update_time)
                VALUES (?,?,UTC_TIMESTAMP(3),UTC_TIMESTAMP(3))
                """, id, EXTERNAL);
    }

    private void clearCandidateFixtures() {
        long last = PAGE_BUSINESS + 11;
        jdbc.update("DELETE FROM t_presales_oa_source WHERE support_id BETWEEN ? AND ?", PAGE_BUSINESS, last);
        jdbc.update("DELETE FROM t_issue_participant WHERE issue_id BETWEEN ? AND ?", PAGE_BUSINESS, last);
        jdbc.update("DELETE FROM t_issue WHERE id BETWEEN ? AND ?", PAGE_BUSINESS, last);
        jdbc.update("DELETE FROM t_presales_support_participant WHERE support_id BETWEEN ? AND ?", PAGE_BUSINESS, last);
        jdbc.update("DELETE FROM t_presales_support WHERE id BETWEEN ? AND ?", PAGE_BUSINESS, last);
        jdbc.update("DELETE FROM t_rd_project_member WHERE project_id BETWEEN ? AND ?", PAGE_BUSINESS, last);
        jdbc.update("DELETE FROM t_rd_project WHERE id BETWEEN ? AND ?", PAGE_BUSINESS, last);
    }

    private void owner(long id, long person) {
        jdbc.update("""
                INSERT INTO t_issue_participant(issue_id,role,user_id,create_time) VALUES (?,'OWNER',?,UTC_TIMESTAMP(3))
                """, id, person);
    }

    @AfterEach
    void clearAdjustments() {
        if (!fixtureStarted) return;
        jdbc.update("DELETE FROM t_inbox_message WHERE target_type=? AND actor_id BETWEEN ? AND ?", MODULE, ADMIN, EXTERNAL);
        jdbc.update("""
                DELETE m FROM t_comment_mention m JOIN t_comment c ON c.id=m.comment_id
                WHERE c.target_type=? AND c.author_id BETWEEN ? AND ?
                """, MODULE, ADMIN, EXTERNAL);
        for (int depth = 1; depth >= 0; depth--) {
            jdbc.update("DELETE FROM t_comment WHERE target_type=? AND author_id BETWEEN ? AND ? AND depth=?",
                    MODULE, ADMIN, EXTERNAL, depth);
        }
        jdbc.update("""
                DELETE rel FROM t_performance_adjustment_attachment rel
                JOIN t_performance_adjustment a ON a.id=rel.adjustment_id
                WHERE a.user_id BETWEEN ? AND ?
                """, ADMIN, EXTERNAL);
        jdbc.update("DELETE FROM t_performance_adjustment WHERE user_id BETWEEN ? AND ?", ADMIN, EXTERNAL);
        jdbc.update("DELETE FROM t_file WHERE upload_purpose='PERF_ADJUSTMENT_ATTACHMENT' AND uploaded_by BETWEEN ? AND ?",
                ADMIN, EXTERNAL);
        jdbc.update("DELETE FROM t_operation_log WHERE actor_id BETWEEN ? AND ? AND target_type=?", ADMIN, EXTERNAL, MODULE);
    }

    @AfterAll
    void clearFixtures() {
        if (!fixtureStarted) return;
        clearAdjustments();
        jdbc.update("DELETE FROM t_issue_participant WHERE issue_id IN (?,?)", MULTI_OWNER, FUTURE_ACTUAL);
        jdbc.update("DELETE FROM t_issue WHERE id IN (?,?)", MULTI_OWNER, FUTURE_ACTUAL);
        jdbc.update("DELETE FROM t_presales_support_participant WHERE support_id=?", SUPPORT);
        jdbc.update("DELETE FROM t_presales_support WHERE id=?", SUPPORT);
        jdbc.update("DELETE FROM t_rd_project_member WHERE project_id=?", PROJECT);
        jdbc.update("DELETE FROM t_rd_project WHERE id=?", PROJECT);
        jdbc.update("DELETE FROM t_operation_log WHERE actor_id BETWEEN ? AND ?", ADMIN, EXTERNAL);
        jdbc.update("DELETE FROM t_user_role WHERE user_id BETWEEN ? AND ?", ADMIN, EXTERNAL);
        jdbc.update("DELETE FROM t_user WHERE id BETWEEN ? AND ?", ADMIN, EXTERNAL);
        jdbc.update("DELETE FROM t_role WHERE id IN (?,?)", EDITOR_ROLE, COMMENTER_ROLE);
        jdbc.update("DELETE FROM t_department WHERE id IN (?,?)", DEPT_A, DEPT_B);
    }

    @TestConfiguration
    static class FixedClock {
        @Bean
        @Primary
        BusinessClock adjustmentClock() {
            return new BusinessClock() {
                @Override public LocalDate businessDate() { return TODAY; }
            };
        }
    }
}
