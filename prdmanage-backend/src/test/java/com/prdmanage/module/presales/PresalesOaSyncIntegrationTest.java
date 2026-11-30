package com.prdmanage.module.presales;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.prdmanage.common.BusinessClock;
import com.sun.net.httpserver.HttpServer;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.format.DateTimeFormatter;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

@EnabledIfEnvironmentVariable(named = "PRD_PRESALES_IT", matches = "true")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@DirtiesContext
class PresalesOaSyncIntegrationTest {
    private static final String SCHEMA = "prdmanage_presales_it";
    private static final String SUPPORT = "/presales-supports";
    private static final String SALES_SYNC = "/oa-sync/presales";
    private static final String ISSUE_SYNC = "/oa-sync";
    private static final ObjectMapper FIXTURE_JSON = new ObjectMapper();
    private static final Map<String, List<JsonNode>> REMOTE = new ConcurrentHashMap<>();
    private static HttpServer fixture;
    private static ExecutorService fixtureWorkers;
    private static Path files;
    private static volatile CyclicBarrier gate;

    @Autowired JdbcClient jdbc;
    @Autowired ObjectMapper json;
    @Autowired BusinessClock clock;
    @LocalServerPort int port;

    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build();
    private final String password = UUID.randomUUID().toString();
    private final String tag = UUID.randomUUID().toString().substring(0, 8);
    private String admin;
    private String reader;
    private String readerId;
    private String adminId;

    @DynamicPropertySource
    static void configure(DynamicPropertyRegistry properties) throws IOException {
        assertThat(System.getenv("PRD_DB_NAME")).isEqualTo(SCHEMA);
        int mysql = isolatedPort("PRD_DB_PORT", 13327);
        int redis = isolatedPort("PRD_REDIS_PORT", 16327);
        files = Files.createTempDirectory("prdmanage-presales-it-");
        startFixture();
        String prefix = "presales-it-" + UUID.randomUUID() + ":";
        properties.add("spring.datasource.url", () -> "jdbc:mysql://127.0.0.1:" + mysql + "/" + SCHEMA
                + "?connectionTimeZone=UTC&forceConnectionTimeZoneToSession=true");
        properties.add("spring.data.redis.host", () -> "127.0.0.1");
        properties.add("spring.data.redis.port", () -> redis);
        properties.add("prdmanage.redis-prefix", () -> prefix);
        properties.add("prdmanage.files.root", files::toString);
        properties.add("prdmanage.files.cleanup-interval", () -> "PT24H");
        properties.add("prdmanage.oa-sync.allowed-urls", PresalesOaSyncIntegrationTest::endpoint);
    }

    private static int isolatedPort(String key, int formalPort) {
        assertThat(System.getenv(key)).as(key).matches("[1-9][0-9]{0,4}");
        int port = Integer.parseInt(System.getenv(key));
        assertThat(port).isBetween(1024, 65535).isNotEqualTo(formalPort);
        return port;
    }

    private static String endpoint() {
        return "http://127.0.0.1:" + fixture.getAddress().getPort() + "/TuShu/getWorkflowInfo";
    }

    private static void startFixture() throws IOException {
        fixture = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        fixtureWorkers = Executors.newFixedThreadPool(2);
        fixture.setExecutor(fixtureWorkers);
        fixture.createContext("/TuShu/getWorkflowInfo", exchange -> {
            try (exchange) {
                var request = FIXTURE_JSON.readTree(exchange.getRequestBody());
                String flow = request.path("wftype").asText();
                boolean valid = exchange.getRequestMethod().equals("POST")
                        && REMOTE.containsKey(flow) && "2026-11-27".equals(request.path("date").asText());
                var both = gate;
                if (valid && both != null) {
                    try {
                        both.await(8, TimeUnit.SECONDS);
                    } catch (Exception failure) {
                        valid = false;
                    }
                }
                byte[] body = FIXTURE_JSON.writeValueAsBytes(Map.of("code", valid ? "0" : "-1",
                        "data", REMOTE.getOrDefault(flow, List.of())));
                exchange.getResponseHeaders().set("Content-Type", "application/json");
                exchange.sendResponseHeaders(200, body.length);
                exchange.getResponseBody().write(body);
            }
        });
        fixture.start();
    }

    @BeforeAll
    void logInUsers() throws Exception {
        assertThat(value("SELECT DATABASE()")).isEqualTo(SCHEMA);
        String hash = new BCryptPasswordEncoder().encode(password);
        String adminName = "ps-admin-" + tag;
        String readerName = "ps-reader-" + tag;
        adminId = user(adminName, hash, true);
        readerId = user(readerName, hash, false);
        admin = login(adminName);
        reader = login(readerName);
    }

    @BeforeEach
    void resetFixture() {
        gate = null;
        REMOTE.clear();
    }

    @AfterAll
    void releaseFixtureAndFiles() throws IOException {
        if (fixture != null) fixture.stop(0);
        if (fixtureWorkers != null) fixtureWorkers.shutdownNow();
        if (files != null) {
            try (var paths = Files.walk(files)) {
                for (Path path : paths.sorted(Comparator.reverseOrder()).toList()) Files.delete(path);
            }
        }
    }

    @Test
    void managesManualSupportImagesAttachmentsCollaborationAndExports() throws Exception {
        var support = manualWithFiles();
        String id = support.path("id").asText();
        var assigned = transition(support, "ASSIGN", Map.of("participants", owners(readerId)), 200);
        assertThat(assigned.path("status").asText()).isEqualTo("IN_PROGRESS");
        assertThat(assigned.path("owners").get(0).path("userId").asText()).isEqualTo(readerId);
        assertThat(assigned.path("assignedOn").asText()).isEqualTo(clock.businessDate().toString());
        assertThat(assigned.path("assignedBy").asText()).isEqualTo(readerId);
        transition(assigned, "RESOLVE", Map.of("solutionHtml", ""), 422);
        var resolved = transition(assigned, "RESOLVE", Map.of("solutionHtml", "<p>本地意见</p>",
                "reportHtml", "<p>本地报告</p>"), 200);
        var dated = write("PUT", SUPPORT + "/" + id, reader, Map.of("version", resolved.path("version").asText(),
                "actualCompletionDate", clock.businessDate().toString()), 200);
        var returned = transition(dated, "RETURN", Map.of("reason", "补充信息"), 200);
        assertThat(returned.path("resolvedBy").isNull()).isTrue();
        assertThat(returned.path("actualCompletionDate").isNull()).isTrue();
        var solvedAgain = transition(returned, "RESOLVE", Map.of("solutionHtml", "<p>再次处理</p>"), 200);
        var closed = transition(solvedAgain, "CLOSE", Map.of(), 200);
        assertThat(closed.path("closedBy").asText()).isEqualTo(readerId);
        assertThat(closed.path("transitions").size()).isEqualTo(5);
        assertCollaboration(closed);
        String list = SUPPORT + "?q=" + url(support.path("title").asText()) + "&status=CLOSED&sort=title,ASC";
        var page = write("GET", list, reader, null, 200);
        assertThat(page.path("total").asInt()).isOne();
        assertThat(page.path("items").get(0).path("owners").get(0).path("userId").asText()).isEqualTo(readerId);
        assertExport(support, "CSV");
        assertExport(support, "XLSX");
    }

    private JsonNode manualWithFiles() throws Exception {
        var imageIds = List.of(upload("PRESALES_REQUIREMENT_IMAGE", true), upload("PRESALES_SOLUTION_IMAGE", true),
                upload("PRESALES_REPORT_IMAGE", true));
        String attachment = upload("PRESALES_ATTACHMENT", false);
        var data = json.createObjectNode().put("title", tag + "售前人工录入")
                .put("requirementHtml", rich(imageIds.get(0))).put("solutionHtml", rich(imageIds.get(1)))
                .put("reportHtml", rich(imageIds.get(2))).put("rdProjectId", "0").put("integrationProjectId", 0)
                .putNull("productId").put("deviceModelId", "").put("softwareProductId", "0");
        data.putArray("requirementImageFileIds").add(imageIds.get(0));
        data.putArray("solutionImageFileIds").add(imageIds.get(1));
        data.putArray("reportImageFileIds").add(imageIds.get(2));
        data.putArray("attachmentFileIds").add(attachment);
        var support = write("POST", SUPPORT, reader, data, 200);
        assertThat(support.path("supportNo").asText()).matches("SUP-[0-9]{6}");
        assertThat(support.path("attachments").size()).isEqualTo(4);
        assertThat(support.path("proposedBy").asText()).isEqualTo(readerId);
        for (String field : List.of("rdProjectId", "integrationProjectId", "productId", "deviceModelId", "softwareProductId")) {
            assertThat(support.path(field).isNull()).as(field).isTrue();
        }
        for (String id : imageIds) assertThat(binary("/files/" + id + "/preview", reader, null, "GET").statusCode()).isEqualTo(200);
        assertThat(binary("/files/" + attachment + "/content", null, null, "GET").statusCode()).isEqualTo(401);
        assertThat(binary("/files/" + attachment + "/content", reader, null, "GET").statusCode()).isEqualTo(200);
        return support;
    }

    private void assertCollaboration(JsonNode support) throws Exception {
        String id = support.path("id").asText();
        String category = value("SELECT id FROM t_dictionary_item WHERE item_code='DELIVERY'");
        var doc = write("POST", "/documents", reader, Map.of("targetType", "PRESALES_SUPPORT", "targetId", id,
                "name", "售前交付文档", "categoryItemId", category, "versionNo", "1.0",
                "fileId", upload("DOCUMENT_VERSION", false), "clientRequestId", tag + "-doc1"), 200);
        var next = write("POST", "/documents/" + doc.path("id").asText() + "/versions", reader,
                Map.of("version", doc.path("version").asText(), "versionNo", "2.0",
                        "fileId", upload("DOCUMENT_VERSION", false), "clientRequestId", tag + "-doc2"), 200);
        assertThat(next.path("savedVersion").path("id").asText()).isNotBlank();
        var candidates = write("GET", SUPPORT + "/" + id + "/comments/mention-candidates?q=ps-admin-" + tag,
                reader, null, 200).path("items");
        assertThat(candidates).anySatisfy(candidate -> {
            assertThat(candidate.path("userId").asText()).isEqualTo(adminId);
            assertThat(candidate.path("status").asText()).isEqualTo("ACTIVE");
        });
        var comment = write("POST", SUPPORT + "/" + id + "/comments", reader, Map.of("clientRequestId", tag + "-comment",
                "body", List.of(Map.of("type", "text", "text", "验证协作"), Map.of("type", "mention", "userId", adminId)),
                "attachmentFileIds", List.of(upload("COMMENT_ATTACHMENT", false))), 200);
        assertThat(comment.path("attachments").size()).isOne();
        var messages = write("GET", "/inbox", admin, null, 200).path("items");
        assertThat(messages).anySatisfy(message -> {
            assertThat(message.path("commentId").asText()).isEqualTo(comment.path("id").asText());
            assertThat(message.path("targetType").asText()).isEqualTo("PRESALES_SUPPORT");
            assertThat(message.path("targetId").asText()).isEqualTo(id);
        });
    }

    @Test
    void rejectsDeletingReferencedProjectsAndBatchesAllCompletionDateModes() throws Exception {
        var category = value("SELECT id FROM t_dictionary_item WHERE item_code='OA_UNCLASSIFIED'");
        var integration = write("POST", "/integration-projects", reader, Map.of("name", tag + "售前依赖集成",
                "projectType", "OTHER", "customerTypeItemId", category), 200);
        var rd = write("POST", "/rd-projects", reader, Map.of("name", tag + "售前依赖研发", "projectNo", "PS-RD-" + tag,
                "projectType", "SOFTWARE", "developmentType", "ITERATION", "projectSize", "SMALL"), 200);
        String due = clock.businessDate().plusDays(2).toString();
        var referenced = write("POST", SUPPORT, reader, Map.of("title", tag + "依赖验证",
                "requirementHtml", "<p>待处理</p>", "integrationProjectId", integration.path("id").asText(),
                "rdProjectId", rd.path("id").asText(), "requiredCompletionDate", due), 200);
        assertDependency("/integration-projects", integration);
        assertDependency("/rd-projects", rd);
        var detail = support(referenced.path("id").asText());
        assertThat(detail.path("integrationProjectId").asText()).isEqualTo(integration.path("id").asText());
        assertThat(detail.path("rdProjectId").asText()).isEqualTo(rd.path("id").asText());
        var noDate = write("POST", SUPPORT, reader, Map.of("title", tag + "缺完成日期", "requirementHtml", "<p>待处理</p>"), 200);
        var error = batch("RESOLVED", "REQUIRED", null, 422, referenced, noDate);
        assertThat(error.path("conflicts").get(0).asText()).isEqualTo(noDate.path("supportNo").asText());
        assertThat(support(referenced.path("id").asText()).path("status").asText()).isEqualTo("UNASSIGNED");
        assertThat(batch("RESOLVED", "REQUIRED", null, 200, referenced).path("changedCount").asInt()).isOne();
        assertThat(support(referenced.path("id").asText()).path("actualCompletionDate").asText()).isEqualTo(due);
        assertThat(batch("RESOLVED", "TODAY", null, 200, noDate).path("changedCount").asInt()).isOne();
        var loaded = support(noDate.path("id").asText());
        assertThat(loaded.path("actualCompletionDate").asText()).isEqualTo(clock.businessDate().toString());
        String explicit = clock.businessDate().plusDays(1).toString();
        assertThat(batch("CLOSED", "EXPLICIT", explicit, 200, loaded).path("changedCount").asInt()).isOne();
        assertThat(support(loaded.path("id").asText()).path("actualCompletionDate").asText()).isEqualTo(explicit);
    }

    @Test
    void bothFlowsReuseTheSameNewProjectAndPersonWhileBatchesRemainSeparate() throws Exception {
        assertThat(write("GET", SALES_SYNC + "/settings", reader, null, 403).path("errorCode").asText()).isEqualTo("OPERATION_FORBIDDEN");
        configureFlow(ISSUE_SYNC, "BSCM04");
        configureFlow(SALES_SYNC, "SER01");
        String name = tag + "并发验收馆";
        String person = "程并发" + tag;
        String salesNo = "SER-" + tag + "-CONCURRENT";
        String issueNo = "BSCM-" + tag + "-CONCURRENT";
        REMOTE.put("SER01", List.of(sales(salesNo, name, person)));
        REMOTE.put("BSCM04", List.of(json.createObjectNode().put("DANH", issueNo).put("KEHMC", name)
                .put("SHENQR", person).put("SHENQRQ", "2026-11-25").put("WENTCLGCS", person)
                .put("XIANGXMS", "双流程并发验收").put("LIUCZT", "未归档").put("RENWULX", "问题")));
        gate = new CyclicBarrier(2);
        String issueRun = start(ISSUE_SYNC);
        String salesRun = start(SALES_SYNC);
        assertThat(done(ISSUE_SYNC, issueRun).path("createdCount").asInt()).isOne();
        assertThat(done(SALES_SYNC, salesRun).path("createdCount").asInt()).isOne();
        gate = null;
        assertThat(value("SELECT COUNT(*) FROM t_integration_project WHERE name=?", name)).isEqualTo("1");
        assertThat(value("SELECT COUNT(*) FROM t_user WHERE display_name=?", person)).isEqualTo("1");
        var synchronizedSale = byNumber(salesNo);
        assertThat(value("SELECT integration_project_id FROM t_issue WHERE issue_no=?", issueNo))
                .isEqualTo(synchronizedSale.path("integrationProjectId").asText());
        assertThat(value("SELECT proposed_by FROM t_issue WHERE issue_no=?", issueNo))
                .isEqualTo(synchronizedSale.path("proposedBy").asText());
        assertThat(write("GET", ISSUE_SYNC + "/runs/latest", admin, null, 200).path("runId").asText()).isEqualTo(issueRun);
    }

    @Test
    void preservesManualValuesOnUnchangedAndChangedSourceAndAcknowledgesDrift() throws Exception {
        configureFlow(SALES_SYNC, "SER01");
        String no = "SER-" + tag + "-REPLAY";
        var incoming = sales(no, tag + "回放验收馆", "陈回放" + tag);
        REMOTE.put("SER01", List.of(incoming));
        assertThat(runSales().path("createdCount").asInt()).isOne();
        var original = byNumber(no);
        String id = original.path("id").asText();
        assertThat(original.path("status").asText()).isEqualTo("IN_PROGRESS");
        assertThat(original.path("solutionHtml").asText()).contains("处理意见");
        assertThat(original.path("reportHtml").asText()).contains("支持报告");
        var imported = source(id);
        assertThat(imported.path("rawRows").get(0).size()).isEqualTo(11);
        assertThat(imported.path("pendingReasons")).isEmpty();
        assertThat(runSales().path("unchangedCount").asInt()).isOne();
        assertThat(support(id).path("version")).isEqualTo(original.path("version"));
        var manual = write("PUT", SUPPORT + "/" + id, reader, Map.of("version", original.path("version").asText(),
                "title", "人工标题", "solutionHtml", "<p>人工解决</p>", "reportHtml", "<p>人工报告</p>",
                "participants", owners(readerId)), 200);
        assertReplay(id, manual, true);
        var review = source(id);
        write("POST", SUPPORT + "/" + id + "/oa-source/acknowledge", reader,
                Map.of("contentHash", review.path("contentHash").asText()), 200);
        var unrelated = write("PUT", SUPPORT + "/" + id, reader,
                Map.of("version", manual.path("version").asText(), "description", "无关说明"), 200);
        assertReplay(id, unrelated, false);
        REMOTE.put("SER01", List.of(incoming.deepCopy().put("KEFXQMS", "OA 后续变更内容。")
                .put("YIJIAN_RWFZR", "OA 变更意见").put("BAOGAO1", "OA 变更报告")));
        assertThat(runSales().path("updatedCount").asInt()).isOne();
        var changed = support(id);
        assertManualValues(changed);
        assertThat(changed.path("requirementHtml").asText()).contains("OA 后续变更内容");
        assertThat(source(id).path("pendingReasons").toString()).contains("CONFLICT");
        var correction = write("PUT", SALES_SYNC + "/" + id + "/customer", admin,
                Map.of("version", changed.path("version").asText(), "customerName", tag + "修正验收馆"), 200);
        assertThat(correction.path("customerName").asText()).isEqualTo(tag + "修正验收馆");
        assertThat(support(id).path("integrationProjectName").asText()).isEqualTo(tag + "修正验收馆");
    }

    @Test
    void historicalStatusUsesExpectedDateAndKeepsClosureForConflictingChangedOaSource() throws Exception {
        String cutoff = "2001-06-20";
        String expected = "2001-06-25";
        String no = "SER-" + tag + "-HISTORY";
        configureFlow(SALES_SYNC, "SER01");
        var incoming = sales(no, tag + "历史验收馆", "程历史" + tag).put("SHENQRQ", cutoff);
        REMOTE.put("SER01", List.of(incoming));
        assertThat(runSales().path("createdCount").asInt()).isOne();
        var original = byNumber(no);
        String id = original.path("id").asText();
        var manual = write("PUT", SUPPORT + "/" + id, admin, Map.of("version", original.path("version").asText(),
                "expectedCompletionDate", expected, "requiredCompletionDate", "2001-06-23", "description", "原说明"), 200);
        assertThat(manual.path("expectedCompletionDate").asText()).isEqualTo(expected);
        assertThat(write("GET", SUPPORT + "?q=" + url(no) + "&superOverdue=true", admin, null, 200)
                .path("total").asInt()).isOne();
        assertThat(write("GET", SUPPORT + "/historical-status/candidates", reader, null, 403)
                .path("errorCode").asText()).isEqualTo("OPERATION_FORBIDDEN");
        historicalSelected(reader, cutoff, manual, 403);
        assertThat(write("GET", SUPPORT + "/historical-status/candidates", admin, null, 200)
                .path("defaultCutoffDate").asText()).isEqualTo(clock.businessDate().minusYears(1).toString());
        var candidates = write("GET", SUPPORT + "/historical-status/candidates?cutoffDate=" + cutoff, admin, null, 200)
                .path("page").path("items");
        assertThat(candidates).anySatisfy(row -> {
            assertThat(row.path("id").asText()).isEqualTo(id);
            assertThat(row.path("targetActualCompletionDate").asText()).isEqualTo(expected);
            assertThat(row.path("version").isTextual()).isTrue();
        });
        var error = historicalSelected(admin, "2001-06-19", manual, 422);
        assertThat(error.path("conflicts").get(0).asText()).isEqualTo(no);
        assertThat(support(id).path("version")).isEqualTo(manual.path("version"));
        assertThat(historicalSelected(admin, cutoff, manual, 200).path("updatedCount").asInt()).isOne();
        assertHistoricalOaReplay(incoming, id, expected);
    }

    private void assertHistoricalOaReplay(ObjectNode incoming, String id, String expected) throws Exception {
        var closed = support(id);
        String description = "原说明\n强制历史状态更新，源状态：处理中，更新日期"
                + clock.businessDate().format(DateTimeFormatter.BASIC_ISO_DATE) + "，更新人：ps-admin-" + tag;
        assertThat(closed.path("description").asText()).isEqualTo(description);
        assertThat(closed.path("transitions").get(0).path("action").asText()).isEqualTo("BATCH_STATUS");
        assertThat(value("SELECT COUNT(*) FROM t_operation_log WHERE target_id=? AND target_type='PRESALES_SUPPORT'"
                + " AND action='HISTORICAL_STATUS'", id)).isEqualTo("1");
        REMOTE.put("SER01", List.of(incoming.deepCopy().put("KEFXQMS", "矛盾未归档来源").put("GUIDRQ", "2001-06-30")));
        assertThat(runSales().path("updatedCount").asInt()).isOne();
        var frozen = support(id);
        assertThat(frozen.path("status").asText()).isEqualTo("CLOSED");
        assertThat(frozen.path("version")).isEqualTo(closed.path("version"));
        assertThat(frozen.path("description").asText()).isEqualTo(description);
        assertThat(frozen.path("actualCompletionDate").asText()).isEqualTo(expected);
        assertThat(source(id).path("pendingReasons").toString()).contains("CONFLICT");
        assertThat(historicalMarker(id)).isEqualTo("true");
        REMOTE.put("SER01", List.of(incoming.deepCopy().put("LIUCZT", "已归档").put("GUIDRQ", "2001-06-30")));
        assertThat(runSales().path("updatedCount").asInt()).isOne();
        var formallyClosed = support(id);
        assertThat(formallyClosed.path("description").asText()).isEqualTo(description);
        assertThat(formallyClosed.path("actualCompletionDate").asText()).isEqualTo("2001-06-30");
        assertThat(historicalMarker(id)).isEqualTo("true");
        write("PUT", SUPPORT + "/" + id, admin, Map.of("version", formallyClosed.path("version").asText(),
                "status", "IN_PROGRESS", "participants", owners(readerId)), 200);
        assertThat(historicalMarker(id)).isNull();
    }

    @Test
    void historicalAllUsesCutoffAndExpectedDateCanBeCleared() throws Exception {
        String cutoff = "1901-01-03";
        var first = write("POST", SUPPORT, admin, Map.of("title", tag + "历史验收",
                "requirementHtml", "<p>隔离数据</p>", "proposedOn", cutoff, "expectedCompletionDate", "1901-01-05"), 200);
        String id = first.path("id").asText();
        String filter = "?q=" + url(first.path("supportNo").asText()) + "&overdue=true";
        assertThat(write("GET", SUPPORT + filter, admin, null, 200).path("total").asInt()).isOne();
        var cleared = write("PUT", SUPPORT + "/" + id, admin, Map.of("version", first.path("version").asText(),
                "expectedCompletionDate", ""), 200);
        assertThat(cleared.path("expectedCompletionDate").isNull()).isTrue();
        assertThat(write("GET", SUPPORT + filter, admin, null, 200).path("total").asInt()).isZero();
        var result = write("POST", SUPPORT + "/historical-status", admin, Map.of("cutoffDate", cutoff,
                "scope", "ALL_MATCHING"), 200);
        assertThat(result.path("updatedCount").asInt()).isOne();
        var closed = support(id);
        assertThat(closed.path("actualCompletionDate").asText()).isEqualTo(cutoff);
        assertThat(historicalSelected(admin, cutoff, closed, 200).path("skippedCount").asInt()).isOne();
    }

    private JsonNode historicalSelected(String token, String cutoff, JsonNode row, int status) throws Exception {
        return write("POST", SUPPORT + "/historical-status", token, Map.of("scope", "SELECTED", "cutoffDate", cutoff,
                "items", List.of(Map.of("id", row.path("id").asText(), "version", row.path("version").asText()))), status);
    }

    private String historicalMarker(String id) {
        return jdbc.sql("SELECT JSON_UNQUOTE(JSON_EXTRACT(mapping_values,'$.historicalClosed'))"
                + " FROM t_presales_oa_source WHERE support_id=?").param(id).query(String.class).optional().orElse(null);
    }

    private void assertReplay(String id, JsonNode before, boolean pending) throws Exception {
        var rerun = runSales();
        assertThat(rerun.path("unchangedCount").asInt()).isOne();
        assertThat(rerun.path("pendingCount").asInt()).isEqualTo(pending ? 1 : 0);
        var after = support(id);
        assertThat(after.path("version")).isEqualTo(before.path("version"));
        assertManualValues(after);
        assertThat(source(id).path("pendingReasons").toString().contains("CONFLICT")).isEqualTo(pending);
    }

    private void assertManualValues(JsonNode support) {
        assertThat(support.path("title").asText()).isEqualTo("人工标题");
        assertThat(support.path("solutionHtml").asText()).isEqualTo("<p>人工解决</p>");
        assertThat(support.path("reportHtml").asText()).isEqualTo("<p>人工报告</p>");
        assertThat(support.path("participants").get(0).path("userId").asText()).isEqualTo(readerId);
    }

    private ObjectNode sales(String number, String customer, String person) {
        var row = json.createObjectNode();
        OaPresalesBatch.FIELDS.forEach(field -> row.put(field, ""));
        return row.put("DANH", number).put("KEHMC", customer).put("SHENQR", person + "（备注）")
                .put("RENWCLR", person + "(50000)，" + person).put("SHENQRQ", "2026-11-25")
                .put("QICR", "测试起草人").put("LIUCZT", "未归档").put("KEFXQMS", "业务标题。<br>业务描述")
                .put("YIJIAN_RWFZR", "OA 处理意见").put("BAOGAO1", "OA 支持报告");
    }

    private void configureFlow(String base, String flow) throws Exception {
        var stored = write("GET", base + "/settings", admin, null, 200);
        assertThat(stored.path("workflowType").asText()).isEqualTo(flow);
        assertThat(stored.path("version").isTextual()).isTrue();
        var data = json.createObjectNode().put("enabled", true).put("endpointUrl", endpoint())
                .put("startDate", "2026-11-27").put("timeoutSeconds", 16).put("version", stored.path("version").asText());
        if ("BSCM04".equals(flow)) data.set("priorityItemId", stored.path("priorityItemId"));
        write("PUT", base + "/settings", admin, data, 200);
    }

    private JsonNode runSales() throws Exception {
        return done(SALES_SYNC, start(SALES_SYNC));
    }

    private String start(String base) throws Exception {
        return write("POST", base + "/runs", admin, null, 202).path("runId").asText();
    }

    private JsonNode done(String base, String id) throws Exception {
        for (int attempt = 0; attempt < 120; attempt++) {
            var result = write("GET", base + "/runs/" + id, admin, null, 200);
            if ("DONE".equals(result.path("stage").asText())) {
                assertThat(result.path("status").asText()).as("批次结束状态 %s", result).isEqualTo("SUCCEEDED");
                return result;
            }
            Thread.sleep(100);
        }
        throw new AssertionError("同步未按时结束");
    }

    private JsonNode byNumber(String number) throws Exception {
        String id = value("SELECT id FROM t_presales_support WHERE support_no=?", number);
        return support(id);
    }

    private JsonNode support(String id) throws Exception {
        return write("GET", SUPPORT + "/" + id, reader, null, 200);
    }

    private JsonNode source(String id) throws Exception {
        return write("GET", SUPPORT + "/" + id + "/oa-source", reader, null, 200);
    }

    private JsonNode transition(JsonNode support, String action, Map<String, ?> fields, int status) throws Exception {
        ObjectNode body = json.valueToTree(fields);
        body.put("action", action).put("version", support.path("version").asText());
        return write("POST", SUPPORT + "/" + support.path("id").asText() + "/transitions", reader, body, status);
    }

    private JsonNode batch(String status, String mode, String date, int code, JsonNode... supports) throws Exception {
        var body = json.createObjectNode().put("targetStatus", status).put("completionDateMode", mode);
        if (date != null) body.put("actualCompletionDate", date);
        var items = body.putArray("items");
        for (var support : supports) items.addObject().setAll(Map.of("id", support.path("id"), "version", support.path("version")));
        return write("POST", SUPPORT + "/batch-status", reader, body, code);
    }

    private void assertDependency(String base, JsonNode project) throws Exception {
        assertThat(project.path("status").asText()).isEqualTo("NOT_STARTED");
        var error = write("DELETE", base + "/" + project.path("id").asText() + "?version=" + project.path("version").asText(),
                reader, null, 409);
        assertThat(error.path("errorCode").asText()).isEqualTo("DEPENDENCY_EXISTS");
    }

    private void assertExport(JsonNode support, String format) throws Exception {
        var response = binary(SUPPORT + "/exports", reader, Map.of("filters", Map.of("q", support.path("title").asText()),
                "scope", "FILTERED_ALL", "format", format), "POST");
        assertThat(response.statusCode()).isEqualTo(200);
        if ("CSV".equals(format)) {
            assertThat(new String(response.body(), StandardCharsets.UTF_8))
                    .contains(support.path("supportNo").asText(), "预计完成日期");
        } else {
            assertThat(response.body()).startsWith((byte) 'P', (byte) 'K');
        }
    }

    private String upload(String purpose, boolean image) throws Exception {
        String boundary = "prdmanage-presales-it";
        String filename = image ? "proof.png" : "proof.txt";
        String preamble = "--" + boundary + "\r\nContent-Disposition: form-data; name=\"uploadPurpose\"\r\n\r\n"
                + purpose + "\r\n--" + boundary + "\r\nContent-Disposition: form-data; name=\"file\"; filename=\""
                + filename + "\"\r\nContent-Type: application/octet-stream\r\n\r\n";
        var body = HttpRequest.BodyPublishers.concat(HttpRequest.BodyPublishers.ofString(preamble),
                HttpRequest.BodyPublishers.ofByteArray(image ? png() : "隔离验收附件".getBytes(StandardCharsets.UTF_8)),
                HttpRequest.BodyPublishers.ofString("\r\n--" + boundary + "--\r\n"));
        var response = http.send(request("/files/uploads", reader).header("Content-Type",
                "multipart/form-data; boundary=" + boundary).POST(body).build(), HttpResponse.BodyHandlers.ofByteArray());
        return data(response, 200).path("fileId").asText();
    }

    private static byte[] png() throws IOException {
        var output = new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(2, 2, BufferedImage.TYPE_INT_RGB), "png", output);
        return output.toByteArray();
    }

    private static String rich(String fileId) {
        return "<p>独立图片</p><img src=\"/api/files/" + fileId + "/preview\">";
    }

    private static List<Map<String, String>> owners(String id) {
        return List.of(Map.of("role", "OWNER", "userId", id));
    }

    private String login(String name) throws Exception {
        return write("POST", "/auth/login", null, Map.of("userNo", name, "password", password), 200)
                .path("accessToken").asText();
    }

    private String user(String name, String hash, boolean admin) {
        jdbc.sql("""
                INSERT INTO t_user (user_no,display_name,department_id,password_hash,status,is_system_admin,create_time,update_time)
                SELECT ?,?,id,?,'ACTIVE',?,UTC_TIMESTAMP(3),UTC_TIMESTAMP(3) FROM t_department WHERE dept_no='ROOT'
                """).params(name, name, hash, admin).update();
        return value("SELECT id FROM t_user WHERE user_no=?", name);
    }

    private String value(String sql, Object... parameters) {
        return jdbc.sql(sql).params(parameters).query(String.class).single();
    }

    private JsonNode write(String method, String path, String token, Object body, int status) throws Exception {
        return data(binary(path, token, body, method), status);
    }

    private HttpResponse<byte[]> binary(String path, String token, Object body, String method) throws Exception {
        var builder = request(path, token);
        var publisher = body == null ? HttpRequest.BodyPublishers.noBody()
                : HttpRequest.BodyPublishers.ofByteArray(json.writeValueAsBytes(body));
        if (body != null) builder.header("Content-Type", "application/json");
        return http.send(builder.method(method, publisher).build(), HttpResponse.BodyHandlers.ofByteArray());
    }

    private HttpRequest.Builder request(String path, String token) {
        var builder = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/api" + path)).timeout(Duration.ofSeconds(10));
        if (token != null) builder.header("Authorization", "Bearer " + token);
        return builder;
    }

    private JsonNode data(HttpResponse<byte[]> response, int status) throws IOException {
        assertThat(response.statusCode()).as("%s %s", response.request().method(), response.uri()).isEqualTo(status);
        return json.readTree(response.body()).path("data");
    }

    private static String url(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }
}
