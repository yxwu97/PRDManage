package com.prdmanage.module.presales;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.reset;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.prdmanage.common.BusinessClock;
import com.prdmanage.module.system.OperationAudit;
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
import java.util.concurrent.CountDownLatch;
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
import org.springframework.boot.test.mock.mockito.SpyBean;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.util.AopTestUtils;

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
    private static final Map<String, JsonNode> LAST_REQUEST = new ConcurrentHashMap<>();
    private static final Map<String, List<JsonNode>> REMOTE = new ConcurrentHashMap<>();
    private static HttpServer fixture;
    private static ExecutorService fixtureWorkers;
    private static Path files;
    private static volatile CyclicBarrier gate;

    @Autowired JdbcClient jdbc;
    @Autowired ObjectMapper json;
    @Autowired BusinessClock clock;
    @Autowired OaPresalesScheduleAdapter scheduled;
    @SpyBean OperationAudit writes;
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
                LAST_REQUEST.put(flow, request);
                boolean valid = exchange.getRequestMethod().equals("POST")
                        && REMOTE.containsKey(flow) && (List.of("COM04", "BSAL05", "SER02").contains(flow)
                        || "2026-11-27".equals(request.path("date").asText()));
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
        LAST_REQUEST.clear();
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
        var dated = write("POST", SUPPORT + "/" + id, reader, Map.of("version", resolved.path("version").asText(),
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
        assertThat(write("POST", SUPPORT, reader, data, 409).path("errorCode").asText()).isEqualTo("OA_SOURCE_READ_ONLY");
        var support = seeded("SER01", reader, readerId, null, data);
        assertThat(support.path("supportNo").asText()).startsWith("OLD-");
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

    // V36-style hand-created rows must be seeded, never recreated through the OA-only entry.
    private JsonNode seeded(String flow, String token, String proposer, String oldDate, Object fields) throws Exception {
        String number = "OLD-" + UUID.randomUUID();
        jdbc.sql("""
                INSERT INTO t_presales_support(workflow_type,support_no,title,status,proposed_by,proposed_on,
                      requirement_html,expected_completion_date,create_time,update_time)
                VALUES (?,?,?,'UNASSIGNED',?,?,'<p>旧资料</p>',?,UTC_TIMESTAMP(3),UTC_TIMESTAMP(3))
                """).params(flow, number, number, proposer, clock.businessDate(), oldDate).update();
        String id = value("SELECT id FROM t_presales_support WHERE support_no=?", number);
        ObjectNode body = json.valueToTree(fields);
        return write("POST", SUPPORT + "/" + id + "?workflowType=" + flow, token, body.put("version", "0"), 200);
    }

    @Test
    void legacyDatesRemainPhysicalOnlyAndCannotBeSetOrCleared() throws Exception {
        for (String flow : List.of("SER01","SER02")) {
            var support = seeded(flow, reader, readerId, "2026-01-10", Map.of("title", tag + "手工记录" + flow));
            String id = support.path("id").asText();
            assertThat(support.path("expectedCompletionDate").isNull()).isTrue();
            String query = "?workflowType=" + flow;
            String filter = query + "&q=" + support.path("supportNo").asText();
            for (String range : List.of("&expectedFrom=2026-01-10","&expectedTo=2026-01-10","&overdue=true")) {
                assertThat(write("GET", SUPPORT + filter + range, reader, null, 200).path("total").asInt()).isZero();
            }
            var input = json.createObjectNode().put("version", support.path("version").asText());
            for (String date : java.util.Arrays.asList("2026-12-15", "", null)) {
                write("POST", SUPPORT + "/" + id + query, reader, input.put("expectedCompletionDate", date), 422);
            }
            assertThat(value("SELECT expected_completion_date FROM t_presales_support WHERE id=?", id)).isEqualTo("2026-01-10");
            assertThat(write("GET", SUPPORT + "/" + id + query, reader, null, 200).path("version")).isEqualTo(support.path("version"));
        }
    }

    @Test
    void everyOaWorkflowRejectsTransitionsMixedBatchesAndAttachmentEdits() throws Exception {
        String number = "READONLY-" + tag;
        for (String flow : List.of("COM04","SER01","BSAL05","SER02")) {
            String query = "?workflowType=" + flow;
            String settings = SALES_SYNC + "/settings" + query;
            var previous = write("GET", settings, admin, null, 200);
            write("POST", settings, admin, Map.of("enabled", true, "endpointUrl", endpoint(),
                    "startDate", "2026-11-27", "timeoutSeconds", 16, "version", previous.path("version").asText()), 200);
            REMOTE.put(flow, List.of(sales(number, tag + "只读验收", "验收人" + tag)
                    .put("YONGHMC", tag + "只读验收").put("KEHUMC", tag + "只读验收")
                    .put("RENWUMC","只读任务").put("RUANJSSNR","只读施工").put("KEHXQMS","只读售后")));
            var manual = seeded(flow, reader, readerId, null, Map.of("title",tag + "手工对照" + flow));
            var options = Map.of("mode","DEFAULT");
            assertThat(runSupported(query, options).path("createdCount").asInt()).isOne();
            var page = write("GET", SUPPORT + query + "&q=" + number, reader, null, 200);
            var item = page.path("items").get(0);
            assertThat(item.path("hasOaSource").asBoolean()).isTrue();
            String path = SUPPORT + "/" + item.path("id").asText();
            var rawDetail = binary(path + query, admin, null, "GET");
            String payload = new String(rawDetail.body(), StandardCharsets.UTF_8);
            assertThat(payload.split("hasOaSource", -1)).hasSize(2);
            var original = data(rawDetail, 200);
            var source = write("GET", path + "/oa-source" + query, admin, null, 200);
            String version = item.path("version").asText();
            assertThat(original.path("hasOaSource").asBoolean()).isTrue();
            var selected = List.of(Map.of("id", manual.path("id").asText(), "version", manual.path("version").asText()),
                    Map.of("id", item.path("id").asText(), "version", version));
            for (String token : List.of(reader,admin)) {
                var writes = Map.of(
                        path + query, Map.of("version",version, "hasOaSource", false, "attachmentFileIds", List.of(), "participants", owners(readerId)),
                        path + "/transitions" + query, Map.of("version",version, "action","ASSIGN","participants",owners(readerId)),
                        SUPPORT + "/batch-status" + query, Map.of("items",selected,"targetStatus","CLOSED","completionDateMode","TODAY"),
                        path + "/oa-source/acknowledge" + query, Map.of("contentHash",source.path("contentHash").asText()));
                for (var entry : writes.entrySet()) {
                    assertThat(write("POST",entry.getKey(),token,entry.getValue(),409).path("errorCode").asText())
                            .as(entry.getKey()).isEqualTo("OA_SOURCE_READ_ONLY");
                }
            }
            assertThat(write("GET", path + query, admin, null, 200)).isEqualTo(original);
            assertThat(write("GET", path + "/oa-source" + query, admin, null, 200)).isEqualTo(source);
            assertThat(write("GET", SUPPORT + "/" + manual.path("id").asText() + query, reader, null, 200)).isEqualTo(manual);
            assertThat(runSupported(query, options).path("unchangedCount").asInt()).isOne();
        }
    }

    @Test
    void scheduledImportUsesServiceDatesOnFirstArrival() throws Exception {
        var day = jdbc.sql("SELECT COALESCE(MAX(business_date),DATE('2026-12-01')) FROM t_oa_schedule_round")
                .query(java.time.LocalDate.class).single().plusDays(1);
        jdbc.sql("""
                INSERT INTO t_oa_schedule_round (business_date,planned_at,schedule_version,authorized_by,state)
                VALUES (?,UTC_TIMESTAMP(3),1,?,'RUNNING')
                """).params(day, adminId).update();
        long round = Long.parseLong(value("SELECT id FROM t_oa_schedule_round WHERE business_date=?", day));
        for (String flow : List.of("COM04","BSAL05","BSCM04","SER01","SER02")) {
            jdbc.sql("INSERT INTO t_oa_schedule_item(round_id,workflow_type,date_kind,state) VALUES(?,?,?,?)")
                    .params(round, flow, flow.equals("BSAL05") ? "APPLY" : "ARCHIVE",
                            flow.startsWith("SER") ? "PENDING" : "SKIPPED").update();
        }
        var actor = new com.prdmanage.common.CurrentUser(Long.parseLong(adminId), "ps-admin-" + tag, tag, true);
        String number = "SCHEDULE-" + tag;
        for (String flow : List.of("SER01", "SER02")) {
            String query = "?workflowType=" + flow;
            String settings = SALES_SYNC + "/settings" + query;
            var previous = write("GET", settings, admin, null, 200);
            write("POST", settings, admin, Map.of("enabled", true, "endpointUrl", endpoint(),
                    "startDate", "2026-11-27", "timeoutSeconds", 16, "version", previous.path("version").asText()), 200);
            REMOTE.put(flow, List.of(json.createObjectNode().put("DANH", number)
                    .put("SHENQRQ", "2026-12-01").put("YUJWCRQ", "2026-12-15").put("LIUCZT","未归档")
                    .put("KEFXQMS", "定时售前").put("KEHXQMS", "定时售后")));
            assertThat(scheduled.snapshot(flow).starter().start(actor, round)).isTrue();
            org.awaitility.Awaitility.await().atMost(Duration.ofSeconds(10)).until(() -> value(
                    "SELECT state FROM t_oa_schedule_item WHERE round_id=? AND workflow_type=?", round, flow).equals("SUCCEEDED"));
            var page = write("GET", SUPPORT + query + "&q=" + number, admin, null, 200);
            assertThat(page.path("total").asInt()).isOne();
            var first = page.path("items").get(0);
            assertThat(first.path("expectedCompletionDate").asText()).isEqualTo("2026-12-15");
            assertThat(first.path("proposerName").asText()).isEqualTo("来源未提供");
            assertThat(runSupported(query, Map.of("mode","DEFAULT")).path("unchangedCount").asInt()).isOne();
        }
    }

    @Test
    void replaysBothServiceDatesIncludingClearsInvalidValuesAndOldForms() throws Exception {
        String number = "DATE-" + tag;
        for (String flow : List.of("SER01","SER02")) {
            String query = "?workflowType=" + flow;
            String settings = SALES_SYNC + "/settings" + query;
            var previous = write("GET", settings, admin, null, 200);
            write("POST", settings, admin, Map.of("enabled", true, "endpointUrl", endpoint(),
                    "startDate", "2026-11-27", "timeoutSeconds", 16, "version", previous.path("version").asText()), 200);
            var incoming = sales(number, tag + "日期核对", "测试员" + tag).put("LIUCZT", "已归档")
                    .put("GUIDRQ", "2026-12-18").put("YONGHMC", tag + "日期核对")
                    .put("FUWRY", "测试员" + tag).put("KEHXQMS", "日期验收")
                    .put("NODENAME", "00结束").put("TJRQ05", "2026-12-17").put("TJRQ05D", "2026-12-17");
            incoming.remove("YUJWCRQ");
            var options = Map.of("mode", "DEFAULT");
            REMOTE.put(flow, List.of(incoming));
            assertThat(runSupported(query, options).path("createdCount").asInt()).isOne();
            String id = value("SELECT id FROM t_presales_support WHERE support_no=? AND workflow_type=?", number, flow);
            String path = SUPPORT + "/" + id;
            var original = write("GET", path + query, admin, null, 200);
            assertThat(original.path("expectedCompletionDate").isNull()).isTrue();
            assertThat(original.path("status").asText()).isEqualTo("CLOSED");
            long version = original.path("version").asLong();
            String last = null;
            for (String input : List.of("2026-12-15","2026-12-16","2026-12-16","absent","2026-02-30","conflict","clear","2026-02-30","2026-12-15")) {
                ObjectNode row = incoming.deepCopy();
                if (input.equals("clear")) row.putNull("YUJWCRQ");
                else if (!input.equals("absent")) row.put("yujwcrq", input.equals("conflict") ? "2026-12-16" : input);
                REMOTE.put(flow, input.equals("conflict")
                        ? List.of(row, row.deepCopy().put("yujwcrq","2026-12-15")) : List.of(row));
                var result = runSupported(query, options);
                String expected = input.startsWith("2026-12") ? input : input.equals("clear") ? null : last;
                if (!java.util.Objects.equals(expected, last)) version++;
                var detail = write("GET", path + query, admin, null, 200);
                assertThat(detail.path("expectedCompletionDate").asText(null)).as("%s %s", flow, input).isEqualTo(expected);
                assertThat(detail.path("version").asLong()).isEqualTo(version);
                assertThat(detail.path("actualCompletionDate")).isEqualTo(original.path("actualCompletionDate"));
                assertThat(detail.path("proposedOn")).isEqualTo(original.path("proposedOn"));
                var source = write("GET", path + "/oa-source" + query, admin, null, 200);
                assertThat(source.path("rawRows").get(0).has("YUJWCRQ")).isEqualTo(!input.equals("absent"));
                String state = input.startsWith("2026-12") ? "VALUE" : input.equals("clear") ? "CLEARED"
                        : input.equals("absent") ? "CARRIED" : "INVALID";
                assertThat(source.path("expectedState").asText()).isEqualTo(state);
                assertThat(source.path("expectedDate").asText(null)).isEqualTo(expected);
                if (!java.util.Objects.equals(expected, last)) {
                    assertThat(oaAuditCount(id, result.path("runId").asText())).isEqualTo("1");
                }
                assertThat(value("""
                        SELECT CONCAT(f.expected_state,':',IFNULL(f.plan_on,'-'))
                        FROM t_review_observation o JOIN t_review_oa_fact f ON f.id=o.fact_id
                        WHERE o.workflow_type=? AND o.run_id=? AND o.danh=?
                        """, flow, result.path("runId").asText(), number)).isEqualTo(state + ":" + (expected == null ? "-" : expected));
                last = expected;
            }
            var current = write("GET", path + query, reader, null, 200);
            for (String token : List.of(reader, admin)) {
                for (String date : java.util.Arrays.asList("2026-12-15", "2026-12-16", null)) {
                    var body = json.createObjectNode().put("version", current.path("version").asText()).put("expectedCompletionDate", date);
                    assertThat(write("POST", path + query, token, body, 409).path("errorCode").asText()).isEqualTo("OA_SOURCE_READ_ONLY");
                }
            }
            assertThat(write("GET", path + query, reader, null, 200)).isEqualTo(current);
            var list = write("GET", SUPPORT + query + "&q=" + number + "&expectedFrom=2026-12-15&expectedTo=2026-12-15", reader, null, 200);
            assertThat(list.path("total").asInt()).isOne();
            assertThat(list.path("items").get(0).path("expectedCompletionDate").asText()).isEqualTo("2026-12-15");
            var download = binary(SUPPORT + "/exports", reader, Map.of("filters", Map.of("workflowType", flow, "q", number,
                    "expectedFrom", "2026-12-15", "expectedTo", "2026-12-15"), "scope", "FILTERED_ALL", "format", "XLSX"), "POST");
            assertThat(download.statusCode()).isEqualTo(200);
            try (var book = org.apache.poi.ss.usermodel.WorkbookFactory.create(new java.io.ByteArrayInputStream(download.body()))) {
                var sheet = book.getSheetAt(0);
                assertThat(sheet.getLastRowNum()).isEqualTo(1);
                assertThat(sheet.getRow(1).getCell(0).toString()).isEqualTo(number);
                assertThat(new org.apache.poi.ss.usermodel.DataFormatter().formatCellValue(sheet.getRow(1).getCell(14)))
                        .isEqualTo("2026-12-15");
            }
        }
    }

    @Test
    void failedBatchCannotChangeTheTrustedDateOrItsNextBaseline() throws Exception {
        configureFlow(SALES_SYNC, "SER01");
        String no = "DATE-FAIL-" + tag;
        var valid = sales(no, tag + "失败对照", "验收员" + tag).put("YUJWCRQ", "2026-12-15");
        REMOTE.put("SER01", List.of(valid));
        runSales();
        var original = byNumber(no);
        String id = original.path("id").asText();
        for (String date : List.of("", "2026-12-20")) {
            var incoming = valid.deepCopy().put("YUJWCRQ", date);
            REMOTE.put("SER01", List.of(incoming, valid.deepCopy().put("DANH", "")));
            var failed = done(SALES_SYNC, start(SALES_SYNC), "PARTIAL_FAILED");
            assertThat(failed.path("failedCount").asInt()).isOne();
            assertThat(failed.path("failureExportable").asBoolean()).isTrue();
            assertThat(support(id).path("expectedCompletionDate").asText()).isEqualTo("2026-12-15");
            assertThat(source(id).path("expectedDate").asText()).isEqualTo("2026-12-15");
            var absent = valid.deepCopy();
            absent.remove("YUJWCRQ");
            REMOTE.put("SER01", List.of(absent));
            var next = runSales();
            assertThat(source(id).path("expectedState").asText()).isEqualTo("CARRIED");
            assertThat(value("""
                    SELECT f.plan_on FROM t_review_observation o JOIN t_review_oa_fact f ON f.id=o.fact_id
                    WHERE o.workflow_type='SER01' AND o.run_id=? AND o.danh=?
                    """, next.path("runId").asText(), no)).isEqualTo("2026-12-15");
        }
        REMOTE.put("SER01", List.of(valid.deepCopy().put("YUJWCRQ", "2026-12-20")));
        var success = runSales();
        assertThat(oaAuditCount(id, success.path("runId").asText())).isEqualTo("1");
        assertThat(support(id).path("expectedCompletionDate").asText()).isEqualTo("2026-12-20");
        assertThat(runSales().path("unchangedCount").asInt()).isOne();
        assertThat(support(id).path("version").asLong()).isEqualTo(original.path("version").asLong()+1);
    }

    @Test
    void terminalAuditFailureRetriesWithoutPollingOrDoublePromotion() throws Exception {
        configureFlow(SALES_SYNC, "SER01");
        var row = sales("FINAL-" + tag, tag + "终态重试", "验收员" + tag).put("YUJWCRQ", "2026-12-15");
        REMOTE.put("SER01", List.of(row));
        runSales();
        var original = byNumber("FINAL-" + tag);
        String id = original.path("id").asText();
        var failed = new CountDownLatch(1);
        var retry = new CountDownLatch(1);
        OperationAudit target = AopTestUtils.getUltimateTargetObject(writes);
        doAnswer(call -> {
            failed.countDown();
            throw new DataAccessResourceFailureException("模拟终态事务回滚");
        }).doAnswer(call -> {
            retry.countDown();
            return call.callRealMethod();
        }).when(target).record(eq(Long.valueOf(adminId)), eq("PRESALES_SUPPORT"), eq(Long.parseLong(id)),
                eq("OA_EXPECTED_DATE"), any(JsonNode.class));
        REMOTE.put("SER01", List.of(row.deepCopy().put("YUJWCRQ", "2026-12-18")));
        String run = start(SALES_SYNC);
        try {
            assertThat(failed.await(10, TimeUnit.SECONDS)).isTrue();
            assertThat(retry.await(12, TimeUnit.SECONDS)).isTrue();
            done(SALES_SYNC, run);
            assertThat(source(id).path("expectedDate").asText()).isEqualTo("2026-12-18");
            assertThat(support(id).path("version").asLong()).isEqualTo(original.path("version").asLong() + 1);
            assertThat(value("SELECT COUNT(*) FROM t_operation_log WHERE target_id=? AND action='OA_EXPECTED_DATE' "
                    + "AND change_summary->>'$.runId'=?", id, run)).isEqualTo("1");
        } finally {
            reset(target);
        }
    }

    @Test
    void cancellationAndRecoveryDiscardDatesAfterTheFirstCommit() throws Exception {
        configureFlow(SALES_SYNC, "SER01");
        var first = sales("A-" + tag, tag + "中断对照", "验收员" + tag).put("YUJWCRQ", "2026-12-15");
        var second = first.deepCopy().put("DANH", "B-" + tag);
        REMOTE.put("SER01", List.of(first, second));
        runSales();
        String id = byNumber("A-" + tag).path("id").asText();
        long other = byNumber("B-" + tag).path("id").asLong();
        var original = support(id);
        String interrupted = null;
        for (boolean recovery : List.of(false, true)) {
            var paused = new CountDownLatch(1);
            var resume = new CountDownLatch(1);
            OperationAudit target = AopTestUtils.getUltimateTargetObject(writes);
            doAnswer(call -> {
                paused.countDown();
                if (!resume.await(15, TimeUnit.SECONDS)) throw new AssertionError("未恢复同步");
                return call.callRealMethod();
            }).when(target).record(eq(Long.valueOf(adminId)), eq("PRESALES_SUPPORT"), eq(other),
                    eq("OA_UPDATE"), any(JsonNode.class));
            REMOTE.put("SER01", List.of(first.deepCopy().put("YUJWCRQ", recovery ? "2026-12-20" : ""),
                    second.deepCopy().put("YUJWCRQ", recovery ? "2026-12-22" : "2026-12-21")));
            String run = start(SALES_SYNC);
            try {
                assertThat(paused.await(10, TimeUnit.SECONDS)).isTrue();
                assertThat(support(id).path("expectedCompletionDate").asText()).isEqualTo("2026-12-15");
                if (recovery) {
                    com.prdmanage.module.issue.OaSyncRunMapper.forPresales(jdbc, clock, json).recover();
                } else {
                    write("POST", SALES_SYNC + "/runs/" + run + "/cancel", admin, null, 200);
                }
            } finally {
                resume.countDown();
            }
            done(SALES_SYNC, run, "FAILED");
            interrupted = run;
            reset(target);
            assertThat(source(id).path("expectedDate").asText()).isEqualTo("2026-12-15");
            assertThat(support(id).path("version")).isEqualTo(original.path("version"));
            assertThat(value("SELECT COUNT(*) FROM t_operation_log WHERE target_id=? AND action='OA_EXPECTED_DATE' "
                    + "AND change_summary->>'$.runId'=?", id, run)).isEqualTo("0");
        }
        // Replay the exact first row from the interrupted run, including its already-stored hash.
        String resumed = start(SALES_SYNC);
        for (int i = 0; i < 20 && resumed.equals(interrupted); i++) {
            Thread.sleep(100);
            resumed = start(SALES_SYNC);
        }
        done(SALES_SYNC, resumed);
        assertThat(source(id).path("expectedDate").asText()).isEqualTo("2026-12-20");
        assertThat(support(id).path("version").asLong()).isEqualTo(original.path("version").asLong() + 1);
        assertThat(oaAuditCount(id, resumed)).isEqualTo("1");
        assertThat(runSales().path("unchangedCount").asInt()).isEqualTo(2);
    }

    @Test
    void alternatingServiceDatesKeepDifferentDaysForTheSameNumber() throws Exception {
        String no = "CROSS-" + tag;
        var original = sales(no, tag + "日期对照", "核对员" + tag).put("LIUCZT", "已归档")
                .put("GUIDRQ","2026-12-18").put("NODENAME","00结束").put("YONGHMC",tag+"日期对照")
                .put("FUWRY","核对员"+tag).put("KEHXQMS","同号验收")
                .put("TJRQ05","2026-12-17").put("TJRQ05D","2026-12-17");
        var ids = new java.util.HashMap<String,String>();
        var dates = new java.util.HashMap<String,String>();
        var snapshots = new java.util.HashMap<String,JsonNode>();
        for (String step : List.of("SER01:15","SER02:16","SER01:14","SER02:-","SER01:-","SER02:16","SER01:15")) {
            String changed = step.substring(0,5);
            String day = step.endsWith("-") ? null : "2026-12-" + step.substring(6);
            String query = "?workflowType=" + changed;
            if (!ids.containsKey(changed)) {
                var config = write("GET", SALES_SYNC+"/settings"+query, admin,null,200);
                write("POST", SALES_SYNC+"/settings"+query,admin,Map.of("enabled",true,"endpointUrl",endpoint(),
                        "startDate","2026-11-27","timeoutSeconds",16,"version",config.path("version").asText()),200);
            }
            REMOTE.put(changed, List.of(original.deepCopy().put("YUJWCRQ",day)));
            var result = runSupported(query,Map.of("mode","DEFAULT"));
            assertThat(result.path("createdCount").asInt()).isEqualTo(ids.containsKey(changed) ? 0 : 1);
            ids.putIfAbsent(changed,value("SELECT id FROM t_presales_support WHERE workflow_type=? AND support_no=?",changed,no));
            dates.put(changed,day);
            for (String flow : ids.keySet()) {
                String wanted = dates.get(flow);
                String key = "?workflowType="+flow;
                String path = SUPPORT+"/"+ids.get(flow);
                var detail = write("GET",path+key,admin,null,200);
                var source = write("GET",path+"/oa-source"+key,admin,null,200);
                if (!flow.equals(changed)) assertThat(detail).isEqualTo(snapshots.get(flow));
                snapshots.put(flow,detail);
                assertThat(detail.path("expectedCompletionDate").asText(null)).isEqualTo(wanted);
                assertThat(detail.path("proposedOn").asText()).isEqualTo("2026-11-25");
                assertThat(source.path("expectedDate").asText(null)).isEqualTo(wanted);
                assertThat(source.path("rawRows").get(0).path(flow.equals("SER01")?"TJRQ05D":"TJRQ05").asText())
                        .isEqualTo("2026-12-17");
                String bound = wanted==null ? "2026-12-15" : wanted;
                var page = write("GET",SUPPORT+key+"&q="+no+"&expectedFrom="+bound+"&expectedTo="+bound,admin,null,200);
                assertThat(page.path("total").asInt()).isEqualTo(wanted==null ? 0 : 1);
                if (wanted!=null) assertThat(page.path("items").get(0).path("id").asText()).isEqualTo(ids.get(flow));
                var download=binary(SUPPORT+"/exports",admin,Map.of("filters",Map.of("workflowType",flow,"q",no),
                        "scope","FILTERED_ALL","format","XLSX"),"POST");
                assertThat(download.statusCode()).isEqualTo(200);
                try (var book=org.apache.poi.ss.usermodel.WorkbookFactory.create(new java.io.ByteArrayInputStream(download.body()))) {
                    var sheet=book.getSheetAt(0);
                    assertThat(sheet.getLastRowNum()).isEqualTo(1);
                    assertThat(sheet.getRow(1).getCell(0).toString()).isEqualTo(no);
                    assertThat(new org.apache.poi.ss.usermodel.DataFormatter().formatCellValue(sheet.getRow(1).getCell(14)))
                            .isEqualTo(wanted==null?"":wanted);
                }
            }
        }
    }

    @Test
    void legacySourceShowsUnverifiedBasisUntilTheFirstRefresh() throws Exception {
        configureFlow(SALES_SYNC,"SER01");
        String no="BASIS-"+tag;
        var incoming=sales(no,tag+"旧依据","复核人"+tag).put("YUJWCRQ","2026-12-15");
        REMOTE.put("SER01",List.of(incoming));
        runSales();
        String id=byNumber(no).path("id").asText();
        jdbc.sql("""
                UPDATE t_presales_oa_source o JOIN t_presales_support s ON s.id=o.support_id
                SET o.mapping_values=JSON_REMOVE(o.mapping_values,'$.expectedState'),
                    s.legacy_expected_completion_date='2026-12-10',s.expected_completion_date=NULL
                WHERE s.id=?
                """).param(id).update();
        assertThat(source(id).path("expectedState").asText()).isEqualTo("UNVERIFIED");
        assertThat(source(id).path("expectedDate").isNull()).isTrue();
        runSales();
        assertThat(source(id).path("expectedState").asText()).isEqualTo("VALUE");
        assertThat(source(id).path("expectedDate").asText()).isEqualTo("2026-12-15");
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
        String versionId = next.path("savedVersion").path("id").asText();
        var download = binary("/documents/" + next.path("id").asText() + "/versions/" + versionId + "/download",
                reader, null, "GET");
        assertThat(download.statusCode()).isEqualTo(200);
        assertThat(value("""
                SELECT COUNT(*) FROM t_operation_log WHERE target_type='FILE' AND target_id=?
                  AND action='DOWNLOAD_REQUESTED' AND request_id=?
                """, next.path("savedVersion").path("fileId").asText(),
                download.headers().firstValue("X-Request-Id").orElseThrow())).isEqualTo("1");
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
    void protectsIntegrationButUnlinksDeletedRdProjectAndBatchesAllCompletionDateModes() throws Exception {
        var category = value("SELECT id FROM t_dictionary_item WHERE item_code='OA_UNCLASSIFIED'");
        var integration = write("POST", "/integration-projects", reader, Map.of("name", tag + "售前依赖集成",
                "projectType", "OTHER", "customerTypeItemId", category), 200);
        var rd = write("POST", "/rd-projects", reader, Map.of("name", tag + "售前依赖研发", "projectNo", "PS-RD-" + tag,
                "projectType", "SOFTWARE", "developmentType", "ITERATION", "projectSize", "SMALL"), 200);
        String due = clock.businessDate().plusDays(2).toString();
        var referenced = seeded("SER01", reader, readerId, null, Map.of("title", tag + "依赖验证",
                "requirementHtml", "<p>待处理</p>", "integrationProjectId", integration.path("id").asText(),
                "rdProjectId", rd.path("id").asText(), "requiredCompletionDate", due));
        assertDependency("/integration-projects", integration);
        assertThat(referenced.path("rdProjectId").asText()).isEqualTo(rd.path("id").asText());
        write("DELETE", "/rd-projects/" + rd.path("id").asText() + "?version=" + rd.path("version").asText(),
                reader, null, 200);
        var detail = support(referenced.path("id").asText());
        assertThat(detail.path("integrationProjectId").asText()).isEqualTo(integration.path("id").asText());
        assertThat(detail.path("rdProjectId").isNull()).isTrue();
        assertThat(detail.path("version").asLong()).isEqualTo(referenced.path("version").asLong() + 1);
        assertThat(detail.path("supportNo")).isEqualTo(referenced.path("supportNo"));
        assertThat(detail.path("requiredCompletionDate").asText()).isEqualTo(due);
        referenced = detail;
        var noDate = seeded("SER01", reader, readerId, null, Map.of("title", tag + "缺完成日期", "requirementHtml", "<p>待处理</p>"));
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
        String manual = seeded("SER01", reader, readerId, null, Map.of("title",tag + "文档对照")).path("id").asText();
        assertReadOnlyDocuments("PRESALES_SUPPORT", synchronizedSale.path("id").asText(), manual);
        assertReadOnlyDocuments("ISSUE", value("SELECT id FROM t_issue WHERE issue_no=?", issueNo), manual);
    }

    private void assertReadOnlyDocuments(String type, String id, String manual) throws Exception {
        String category = value("SELECT id FROM t_dictionary_item WHERE item_code='DELIVERY'");
        String key = tag + "-" + type;
        var input = Map.of("targetType", type, "targetId", id, "name", "只读关联", "categoryItemId", category,
                "versionNo", "1.0", "fileId", upload("DOCUMENT_VERSION", false), "clientRequestId", key + "-new");
        assertThat(write("POST", "/documents", reader, input, 409).path("errorCode").asText()).isEqualTo("OA_SOURCE_READ_ONLY");
        var batch = write("POST", "/documents/batch", reader, Map.of("items",List.of(input)), 200);
        assertThat(batch.path("items").get(0).path("error").path("errorCode").asText()).isEqualTo("OA_SOURCE_READ_ONLY");
        assertThat(value("SELECT COUNT(*) FROM t_document WHERE target_type=? AND target_id=?", type,id)).isEqualTo("0");
        var prior = write("POST", "/documents", reader, Map.of("targetType", "PRESALES_SUPPORT", "targetId", manual,
                "name", "旧文档", "categoryItemId", category, "versionNo", "1.0",
                "fileId", upload("DOCUMENT_VERSION", false), "clientRequestId", key + "-old"), 200);
        // Simulate a V36 attachment without creating an OA link through the new API.
        String doc = prior.path("id").asText();
        jdbc.sql("UPDATE t_document SET target_type=?,target_id=? WHERE id=?").params(type, id, doc).update();
        var list = write("GET", "/documents?targetType=" + type + "&targetId=" + id, reader, null, 200);
        assertThat(list.path("items").get(0).path("readOnly").asBoolean()).isTrue();
        assertThat(write("POST", "/documents/" + doc + "/versions", reader, Map.of("version", prior.path("version").asText(),
                "versionNo","2.0", "fileId", upload("DOCUMENT_VERSION", false), "clientRequestId", key + "-replace"), 409)
                .path("errorCode").asText()).isEqualTo("OA_SOURCE_READ_ONLY");
        assertThat(value("SELECT COUNT(*) FROM t_document_version WHERE document_id=?", doc)).isEqualTo("1");
        assertThat(binary("/documents/" + doc + "/versions/" + prior.path("savedVersion").path("id").asText()
                + "/download", reader, null, "GET").statusCode()).isEqualTo(200);
    }

    @Test
    void preservesPriorManualValuesOnReplayAndRejectsNewChangesAndAcknowledgement() throws Exception {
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
        assertThat(imported.path("rawRows").get(0).size()).isEqualTo(OaPresalesBatch.FIELDS.size());
        assertThat(imported.path("pendingReasons")).isEmpty();
        assertThat(runSales().path("unchangedCount").asInt()).isOne();
        assertThat(support(id).path("version")).isEqualTo(original.path("version"));
        write("POST", SUPPORT + "/" + id, reader, Map.of("version", original.path("version").asText(),
                "title", "人工标题", "solutionHtml", "<p>人工解决</p>", "reportHtml", "<p>人工报告</p>",
                "participants", owners(readerId)), 409);
        assertThat(support(id)).isEqualTo(original);
        // Emulate divergence saved before the read-only upgrade.
        jdbc.sql("UPDATE t_presales_support SET title='人工标题',solution_html='<p>人工解决</p>',report_html='<p>人工报告</p>' WHERE id=?")
                .param(id).update();
        jdbc.sql("UPDATE t_presales_support_participant SET user_id=? WHERE support_id=? AND role='OWNER'").params(readerId, id).update();
        var manual = support(id);
        String pendingRun = assertReplay(id, manual, true);
        assertThat(oaAuditCount(id, pendingRun)).isEqualTo("1");
        assertThat(oaAuditCount(id, assertReplay(id, manual, true))).isEqualTo("0");
        var review = source(id);
        write("POST", SUPPORT + "/" + id + "/oa-source/acknowledge", reader,
                Map.of("contentHash", review.path("contentHash").asText()), 409);
        assertThat(source(id)).isEqualTo(review);
        write("POST", SUPPORT + "/" + id, reader,
                Map.of("version", manual.path("version").asText(), "description", "无关说明"), 409);
        assertReplay(id, manual, true);
        REMOTE.put("SER01", List.of(incoming.deepCopy().put("KEFXQMS", "OA 后续变更内容。")
                .put("YIJIAN_RWFZR", "OA 变更意见").put("BAOGAO1", "OA 变更报告")));
        var updated = runSales();
        assertThat(updated.path("updatedCount").asInt()).isOne();
        assertThat(oaAuditCount(id, updated.path("runId").asText())).isEqualTo("1");
        var changed = support(id);
        assertManualValues(changed);
        assertThat(changed.path("requirementHtml").asText()).contains("OA 后续变更内容");
        assertThat(source(id).path("pendingReasons").toString()).contains("CONFLICT");
        write("POST", SALES_SYNC + "/" + id + "/customer", admin,
                Map.of("version", changed.path("version").asText(), "customerName", tag + "修正验收馆"), 409);
        assertThat(support(id)).isEqualTo(changed);
    }

    @Test
    void historicalStatusExcludesOaAndRespectsOlderClosureOnDateChanges() throws Exception {
        String cutoff = "2001-06-20";
        String expected = "2001-06-25";
        String no = "SER-" + tag + "-HISTORY";
        configureFlow(SALES_SYNC, "SER01");
        var incoming = sales(no, tag + "历史验收馆", "程历史" + tag).put("SHENQRQ", cutoff).put("YUJWCRQ",expected);
        REMOTE.put("SER01", List.of(incoming));
        assertThat(runSales().path("createdCount").asInt()).isOne();
        var original = byNumber(no);
        String id = original.path("id").asText();
        write("POST", SUPPORT + "/" + id, admin, Map.of("version", original.path("version").asText(),
                "expectedCompletionDate", expected, "requiredCompletionDate", "2001-06-23", "description", "原说明"), 409);
        assertThat(original.path("expectedCompletionDate").asText()).isEqualTo(expected);
        assertThat(write("GET", SUPPORT + "?q=" + url(no) + "&superOverdue=true", admin, null, 200)
                .path("total").asInt()).isOne();
        assertThat(write("GET", SUPPORT + "/historical-status/candidates", reader, null, 403)
                .path("errorCode").asText()).isEqualTo("OPERATION_FORBIDDEN");
        historicalSelected(reader, cutoff, original, 403);
        assertThat(write("GET", SUPPORT + "/historical-status/candidates", admin, null, 200)
                .path("defaultCutoffDate").asText()).isEqualTo(clock.businessDate().minusYears(1).toString());
        var candidates = write("GET", SUPPORT + "/historical-status/candidates?cutoffDate=" + cutoff, admin, null, 200)
                .path("page").path("items");
        assertThat(candidates).noneMatch(row -> id.equals(row.path("id").asText()));
        assertThat(historicalSelected(admin, cutoff, original, 409).path("errorCode").asText()).isEqualTo("OA_SOURCE_READ_ONLY");
        assertThat(support(id)).isEqualTo(original);
        var manual = seeded("SER01", admin, adminId, null, Map.of("proposedOn",cutoff,"description","原说明"));
        var error = historicalSelected(admin, "2001-06-19", manual, 422);
        assertThat(error.path("conflicts").get(0).asText()).isEqualTo(manual.path("supportNo").asText());
        assertThat(historicalSelected(admin, cutoff, manual, 200).path("updatedCount").asInt()).isOne();
        var updated = support(manual.path("id").asText());
        assertThat(updated.path("transitions").get(0).path("action").asText()).isEqualTo("BATCH_STATUS");
        assertThat(updated.path("description").asText()).contains("原说明","强制历史状态更新",
                clock.businessDate().format(DateTimeFormatter.BASIC_ISO_DATE));
        assertThat(value("SELECT COUNT(*) FROM t_operation_log WHERE target_id=? AND target_type='PRESALES_SUPPORT'"
                + " AND action='HISTORICAL_STATUS'", manual.path("id").asText())).isEqualTo("1");
        // Pre-upgrade closed OA row. Later imports still own its expected date.
        String description = "原说明";
        jdbc.sql("UPDATE t_presales_support SET status='CLOSED', description=?, actual_completion_date=? WHERE id=?")
                .params(description, expected, id).update();
        jdbc.sql("UPDATE t_presales_oa_source SET mapping_values=JSON_SET(mapping_values,'$.historicalClosed',CAST('true' AS JSON)) WHERE support_id=?")
                .param(id).update();
        var closed = support(id);
        REMOTE.put("SER01", List.of(incoming.deepCopy().put("KEFXQMS", "矛盾未归档来源").put("GUIDRQ", "2001-06-30")
                .put("YUJWCRQ","2001-06-27")));
        assertThat(runSales().path("updatedCount").asInt()).isOne();
        var frozen = support(id);
        assertThat(frozen.path("status").asText()).isEqualTo("CLOSED");
        assertThat(frozen.path("version").asLong()).isEqualTo(closed.path("version").asLong()+1);
        assertThat(frozen.path("expectedCompletionDate").asText()).isEqualTo("2001-06-27");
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
        write("POST", SUPPORT + "/" + id, admin, Map.of("version", formallyClosed.path("version").asText(),
                "status", "IN_PROGRESS", "participants", owners(readerId)), 409);
        assertThat(historicalMarker(id)).isEqualTo("true");
    }

    @Test
    void historicalAllUsesCutoffButIgnoresManualExpectedDate() throws Exception {
        String cutoff = "1901-01-03";
        var first = seeded("SER01", admin, adminId, "1901-01-05", Map.of("title", tag + "历史验收",
                "requirementHtml", "<p>隔离数据</p>", "proposedOn", cutoff));
        String id = first.path("id").asText();
        String filter = "?q=" + url(first.path("supportNo").asText()) + "&overdue=true";
        assertThat(write("GET", SUPPORT + filter, admin, null, 200).path("total").asInt()).isZero();
        write("POST", SUPPORT + "/" + id, admin, Map.of("version", first.path("version").asText(),
                "expectedCompletionDate", ""), 422);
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

    private String assertReplay(String id, JsonNode before, boolean pending) throws Exception {
        var rerun = runSales();
        assertThat(rerun.path("unchangedCount").asInt()).isOne();
        assertThat(rerun.path("pendingCount").asInt()).isEqualTo(pending ? 1 : 0);
        var after = support(id);
        assertThat(after.path("version")).isEqualTo(before.path("version"));
        assertManualValues(after);
        assertThat(source(id).path("pendingReasons").toString().contains("CONFLICT")).isEqualTo(pending);
        return rerun.path("runId").asText();
    }

    private String oaAuditCount(String id, String runId) {
        return value("""
                SELECT COUNT(*) FROM t_operation_log WHERE target_type='PRESALES_SUPPORT' AND target_id=?
                  AND action='OA_UPDATE' AND COALESCE(change_summary->>'$.runId',change_summary->>'$.oaRunId')=?
                """, id, runId);
    }

    @Test
    void rollsBackUncommittedOaAuditAndAuditsTheFailureDownload() throws Exception {
        configureFlow(SALES_SYNC, "SER01");
        String no = "SER-" + tag + "-AUDIT-FAILURE";
        REMOTE.put("SER01", List.of(sales(no, tag + "导出验收馆", "陈验收" + tag)));
        assertThat(runSales().path("createdCount").asInt()).isOne();
        var current = byNumber(no);
        String id = current.path("id").asText();
        REMOTE.put("SER01", List.of(sales(no, tag + "导出验收馆", "陈验收" + tag).put("YUJWCRQ","2026-12-15")));
        var snapshot = source(id);
        OperationAudit target = AopTestUtils.getUltimateTargetObject(writes);
        doThrow(new DataAccessResourceFailureException("模拟同步审核写入失败")).when(target)
                .record(eq(Long.valueOf(adminId)), eq("PRESALES_SUPPORT"), eq(Long.parseLong(id)), eq("OA_UPDATE"), any(JsonNode.class));
        String runId;
        try {
            runId = start(SALES_SYNC);
            var failed = done(SALES_SYNC, runId, "FAILED");
            assertThat(failed.path("failedCount").asInt()).isOne();
            assertThat(failed.path("failureExportable").asBoolean()).isTrue();
            assertThat(oaAuditCount(id, runId)).isEqualTo("0");
            assertThat(support(id)).isEqualTo(current);
            assertThat(source(id)).isEqualTo(snapshot);
            assertThat(value("SELECT COUNT(*) FROM t_review_observation WHERE workflow_type='SER01' AND run_id=?", runId)).isEqualTo("0");
            assertThat(source(id).path("pendingReasons").toString()).doesNotContain("CONFLICT");
        } finally {
            reset(target);
        }

        String path = SALES_SYNC + "/runs/" + runId + "/failures.xlsx";
        assertThat(binary(path, reader, null, "GET").statusCode()).isEqualTo(403);
        var download = binary(path, admin, null, "GET");
        assertThat(download.statusCode()).isEqualTo(200);
        assertThat(download.body()).startsWith((byte) 'P', (byte) 'K');
        assertThat(value("""
                SELECT COUNT(*) FROM t_operation_log WHERE target_type='PRESALES_OA_SYNC_RUN' AND target_id=?
                  AND action='FAILURE_EXPORT_REQUESTED' AND change_summary->>'$.format'='XLSX' AND request_id=?
                """, runId, download.headers().firstValue("X-Request-Id").orElseThrow())).isEqualTo("1");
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

    @Test
    void supportsOfDifferentTypesCanShareNumbersButNotRunIdsOrRecords() throws Exception {
        String number = "same-" + tag;
        for (String flow : List.of("COM04", "BSAL05", "SER02")) {
            String query = "?workflowType=" + flow;
            String settings = SALES_SYNC + "/settings" + query;
            var previous = write("GET", settings, admin, null, 200);
            assertThat(previous.path("workflowType").asText()).isEqualTo(flow);
            write("POST", settings, admin, Map.of("enabled", true, "endpointUrl", endpoint(),
                    "startDate", "2026-11-27", "timeoutSeconds", 16, "version", previous.path("version").asText()), 200);
            REMOTE.put(flow, List.of(json.createObjectNode().put("danh", number).put("shenqrq", "2026-12-01")
                    .put("renwumc", "工作任务").put("ruanjssnr", "安装").put("kehxqms", "现场维护")));
            for (String counter : List.of("createdCount", "unchangedCount")) {
                var started = write("POST", SALES_SYNC + "/runs" + query, admin, Map.of("mode", "DEFAULT"), 202);
                String path = SALES_SYNC + "/runs/" + started.path("runId").asText();
                write("GET", path, admin, null, 404);
                JsonNode result = null;
                for (int attempt = 0; attempt < 120; attempt++) {
                    result = write("GET", path + query, admin, null, 200);
                    if ("DONE".equals(result.path("stage").asText())) break;
                    Thread.sleep(100);
                }
                assertThat(LAST_REQUEST.get(flow).path("date").asText()).isEqualTo("2026-11-27");
                assertThat(result.path("workflowType").asText()).isEqualTo(flow);
                assertThat(result.path(counter).asInt()).as("%s %s", flow, result).isOne();
            }
            String id = value("SELECT id FROM t_presales_support WHERE support_no=? AND workflow_type=?", number, flow);
            var support = write("GET", SUPPORT + "/" + id + query, admin, null, 200);
            assertThat(support.path("proposerName").asText()).isEqualTo("来源未提供");
            write("GET", SUPPORT + "/" + id + "/oa-source", admin, null, 404);
            write("GET", SUPPORT + "/" + id + "/oa-source" + query, admin, null, 200);
            if ("COM04".equals(flow)) {
                String path = SUPPORT + "/" + id + query;
                write("POST", path, admin, Map.of("version", support.path("version").asText(),
                        "proposedBy", readerId, "title", "人工修订"), 409);
                assertThat(write("GET", path, admin, null, 200)).isEqualTo(support);
                jdbc.sql("UPDATE t_presales_support SET title='人工修订',proposed_by=?,proposer_missing=FALSE WHERE id=?")
                        .params(readerId,id).update();
                REMOTE.put(flow, List.of(json.createObjectNode().put("DANH", number).put("SHENQRQ", "2026-12-01")
                        .put("RENWUMC", "来源已变更").put("JIHUAWCRQ", "2026-12-10")));
                var incremental = runSupported(query, Map.of("mode", "INCREMENTAL", "startDate", "2026-12-02"));
                assertThat(incremental.path("updatedCount").asInt()).isOne();
                assertThat(LAST_REQUEST.get(flow).path("date").asText()).isEqualTo("2026-12-02");
                var after = write("GET", path, admin, null, 200);
                assertThat(after.path("proposedBy").asText()).isEqualTo(readerId);
                assertThat(after.path("title").asText()).isEqualTo("人工修订");
                assertThat(after.path("expectedCompletionDate").asText()).isEqualTo("2026-12-10");
                assertThat(write("GET", SUPPORT + "/" + id + "/oa-source" + query, admin, null, 200)
                        .path("pendingReasons").toString()).contains("CONFLICT");
                assertThat(runSupported(query, Map.of("mode", "FULL")).path("unchangedCount").asInt()).isOne();
                assertThat(LAST_REQUEST.get(flow).has("date")).isFalse();
                write("POST", SALES_SYNC + "/runs" + query, admin,
                        Map.of("mode", "FULL", "startDate", "2026-11-27"), 422);
                write("POST", SALES_SYNC + "/runs" + query, admin, Map.of("mode", "INCREMENTAL"), 422);
            }
        }
        assertThat(value("SELECT COUNT(*) FROM t_presales_support WHERE support_no=?", number)).isEqualTo("3");
        String task = "?workflowType=COM04";
        String build = "?workflowType=BSAL05";
        gate = new CyclicBarrier(2);
        try {
            var first = write("POST", SALES_SYNC + "/runs" + task, admin, null, 202);
            var repeated = write("POST", SALES_SYNC + "/runs" + task, admin, null, 202);
            assertThat(repeated.path("reused").asBoolean()).isTrue();
            assertThat(repeated.path("runId")).isEqualTo(first.path("runId"));
            String cancel = SALES_SYNC + "/runs/" + first.path("runId").asText() + "/cancel";
            write("POST", cancel + build, admin, null, 404);
            assertThat(runSupported(build, Map.of("mode", "DEFAULT")).path("unchangedCount").asInt()).isOne();
        } finally {
            gate = null;
        }
    }

    private JsonNode runSupported(String query, Map<String, String> input) throws Exception {
        var started = write("POST", SALES_SYNC + "/runs" + query, admin, input, 202);
        String path = SALES_SYNC + "/runs/" + started.path("runId").asText() + query;
        for (int attempt = 0; attempt < 120; attempt++) {
            var result = write("GET", path, admin, null, 200);
            if ("DONE".equals(result.path("stage").asText())) {
                assertThat(result.path("status").asText()).as("%s", result).isEqualTo("SUCCEEDED");
                assertThat(result.path("mode").asText()).isEqualTo(input.get("mode"));
                return result;
            }
            Thread.sleep(100);
        }
        throw new AssertionError("同步未按时结束");
    }

    private void configureFlow(String base, String flow) throws Exception {
        var stored = write("GET", base + "/settings", admin, null, 200);
        assertThat(stored.path("workflowType").asText()).isEqualTo(flow);
        assertThat(stored.path("version").isTextual()).isTrue();
        var data = json.createObjectNode().put("enabled", true).put("endpointUrl", endpoint())
                .put("startDate", "2026-11-27").put("timeoutSeconds", 16).put("version", stored.path("version").asText());
        if ("BSCM04".equals(flow)) data.set("priorityItemId", stored.path("priorityItemId"));
        write("POST", base + "/settings", admin, data, 200);
    }

    private JsonNode runSales() throws Exception {
        return done(SALES_SYNC, start(SALES_SYNC));
    }

    private String start(String base) throws Exception {
        return write("POST", base + "/runs", admin, null, 202).path("runId").asText();
    }

    private JsonNode done(String base, String id) throws Exception {
        return done(base, id, "SUCCEEDED");
    }

    private JsonNode done(String base, String id, String expected) throws Exception {
        for (int attempt = 0; attempt < 120; attempt++) {
            var result = write("GET", base + "/runs/" + id, admin, null, 200);
            if ("DONE".equals(result.path("stage").asText())) {
                assertThat(result.path("status").asText()).as("批次结束状态 %s", result).isEqualTo(expected);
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
