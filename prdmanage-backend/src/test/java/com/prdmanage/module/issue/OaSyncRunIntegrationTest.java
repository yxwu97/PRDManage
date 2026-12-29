package com.prdmanage.module.issue;

import static com.prdmanage.module.auth.PasswordPolicy.DEFAULT_INITIAL_PASSWORD;
import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.prdmanage.PrdManageApplication;
import com.sun.net.httpserver.HttpServer;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.sql.Connection;
import java.sql.DriverManager;
import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.web.servlet.context.ServletWebServerApplicationContext;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

/** OA lifecycle and batch verification against a disposable migrated schema and dedicated Redis. */
@EnabledIfEnvironmentVariable(named = "PRD_OA_SYNC_IT", matches = "true")
class OaSyncRunIntegrationTest {
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final String OA_EXPECTED = "2026-12-05";
    private static final String MANUAL_EXPECTED = "2026-12-07";
    private static final String OLD_SYNC_TIME = "2026-11-20 01:02:03.123";
    private static final String HISTORICAL_DATES = "/issues/historical-dates";
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build();
    private final String tag = UUID.randomUUID().toString().replace("-", "").substring(0, 12);
    private final String account = "OA" + tag.toUpperCase(java.util.Locale.ROOT);
    private final String password = UUID.randomUUID().toString();
    @TempDir Path work;
    private Connection db;
    private HttpServer fixture;
    private volatile List<Map<String, String>> rows = List.of();
    private final LinkedBlockingQueue<String> requestedDates = new LinkedBlockingQueue<>();
    private Process app;
    private Thread outputReader;
    private String base;
    private String token;
    private String trigger;

    @BeforeEach
    void prepare() throws Exception {
        assertThat(System.getenv("PRD_DB_NAME")).as("隔离库名").isEqualTo("prdmanage_oa_it");
        assertThat(System.getenv("PRD_REDIS_PORT")).as("显式指定验收 Redis 端口").isNotBlank();
        String url = System.getenv().getOrDefault("PRD_JDBC_URL", "jdbc:mysql://127.0.0.1:"
                + System.getenv("PRD_DB_PORT") + "/prdmanage_oa_it");
        db = DriverManager.getConnection(url, System.getenv("PRD_DB_USER"), System.getenv("PRD_DB_PASSWORD"));
        assertThat(value("SELECT DATABASE()")).isEqualTo("prdmanage_oa_it");
        try (var insert = db.prepareStatement("""
                INSERT INTO t_user(user_no,display_name,department_id,password_hash,status,is_system_admin,create_time,update_time)
                SELECT ?, 'OA 验收', id, ?, 'ACTIVE', 1, UTC_TIMESTAMP(3), UTC_TIMESTAMP(3)
                FROM t_department WHERE dept_no='ROOT'
                """)) {
            insert.setString(1, account);
            insert.setString(2, new BCryptPasswordEncoder().encode(password));
            assertThat(insert.executeUpdate()).isOne();
        }
        fixture = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        fixture.createContext("/TuShu/getWorkflowInfo", exchange -> {
            try (exchange) {
                JsonNode input = JSON.readTree(exchange.getRequestBody());
                String date = input.path("date").asText();
                requestedDates.add(date);
                boolean valid = exchange.getRequestMethod().equals("POST")
                        && "BSCM04".equals(input.path("wftype").asText()) && date.matches("[0-9]{4}-[0-9]{2}-[0-9]{2}");
                byte[] payload = JSON.writeValueAsBytes(Map.of("code", valid ? "0" : "-1", "data", rows));
                exchange.getResponseHeaders().add("Content-Type", "application/json");
                exchange.sendResponseHeaders(200, payload.length);
                exchange.getResponseBody().write(payload);
            }
        });
        fixture.start();
        startApp(true);
        var settings = api("GET", "/oa-sync/settings", null, 200);
        api("POST", "/oa-sync/settings", Map.of("enabled", true, "endpointUrl", endpoint(),
                "startDate", "2026-11-20", "timeoutSeconds", 20, "priorityItemId", settings.path("priorityItemId").asText(),
                "version", settings.path("version").asText()), 200);
    }

    @AfterEach
    void release() throws Exception {
        try {
            killApp();
            if (fixture != null) fixture.stop(0);
        } finally {
            if (db != null) {
                try { removeTrigger(); } finally { db.close(); }
            }
        }
    }

    @Test
    void rollbackAndReplayWithReorderedSourceRows() throws Exception {
        Files.createFile(work.resolve("release"));
        var first = mappedRow("A", "描述甲", "客户 A");
        var other = mappedRow("A", "描述乙", "客户 A");
        var missing = Map.of("DANH", "  ", "GUIDRQ", "2026-11-21");
        var newCustomer = mappedRow("B", "新客户工单", "客户 B");
        rows = List.of(first, other, missing, newCustomer);
        String beforeIssue = sequence("ISSUE"), beforeCustomer = sequence("CUSTOMER");
        installTrigger("IF NEW.danh = '" + tag + "B' THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='OA IT fixture'; END IF;");
        String firstRun = start();
        awaitStatus(firstRun, "PARTIAL_FAILED");
        assertCounts(firstRun, 1, 0, 0, 2);
        assertThat(value("SELECT COUNT(*) FROM t_oa_sync_failure WHERE run_id=" + firstRun)).isEqualTo("2");
        assertThat(value("SELECT JSON_LENGTH(raw_rows) FROM t_issue_oa_source WHERE danh='" + tag + "A'")).isEqualTo("2");
        assertThat(value("SELECT COUNT(*) FROM t_customer WHERE normalized_name='" + tag + "客户 B'")).isEqualTo("0");
        assertArchiveCounts("A", "1");
        assertArchiveCounts("B", "0");
        assertThat(value("SELECT COUNT(*) FROM t_issue WHERE issue_no='" + tag + "B'")).isEqualTo("0");
        assertThat(sequence("ISSUE")).isEqualTo(beforeIssue);
        assertThat(Long.parseLong(sequence("CUSTOMER")) - Long.parseLong(beforeCustomer)).isEqualTo(2);
        assertThat(value("SELECT proposed_on FROM t_issue WHERE issue_no='" + tag + "A'")).isEqualTo("2026-11-18");
        String issue = value("SELECT issue_id FROM t_issue_oa_source WHERE danh='" + tag + "A'");
        String version = value("SELECT version FROM t_issue WHERE id=" + issue);
        rejectIssueEdit(issue, Map.of("version", version, "title", "人工标题"));
        execute("UPDATE t_issue SET title='人工标题',version=version+1 WHERE id=" + issue);
        String editedVersion = value("SELECT version FROM t_issue WHERE id=" + issue);
        removeTrigger();
        rows = List.of(other, first, missing, newCustomer);
        String secondRun = start();
        awaitStatus(secondRun, "PARTIAL_FAILED");
        assertCounts(secondRun, 1, 0, 1, 1);
        assertThat(value("SELECT version FROM t_issue WHERE id=" + issue)).isEqualTo(editedVersion);
        assertThat(value("SELECT title FROM t_issue WHERE id=" + issue)).isEqualTo("人工标题");
        assertArchiveCounts("B", "1");
        assertImportedWorkOrder("B");
        assertThat(value("SELECT COUNT(*) FROM t_oa_sync_failure WHERE run_id=" + firstRun)).isEqualTo("2");
        rows = List.of(mappedRow("A", "来源已补正", "客户 A"));
        String changed = start();
        awaitStatus(changed, "SUCCEEDED");
        assertCounts(changed, 0, 1, 0, 0);
        assertThat(value("SELECT title FROM t_issue WHERE id=" + issue)).isEqualTo("人工标题");
        assertThat(value("SELECT problem_html FROM t_issue WHERE id=" + issue)).contains("来源已补正");
        assertThat(value("SELECT pending_conflict FROM t_issue_oa_source WHERE issue_id=" + issue)).isEqualTo("1");
        assertThat(sequence("ISSUE")).isEqualTo(beforeIssue);
        assertThat(oaAuditCount(firstRun, "CREATE")).isEqualTo("1");
        assertThat(oaAuditCount(changed, "OA_UPDATE")).isEqualTo("1");
        System.out.printf("V02 first=%s repeat=%s changed=%s%n", firstRun, secondRun, changed);
    }

    @Test
    void skipsOccupiedArchiveNumbersAndAllocatesEachTypeIndependently() throws Exception {
        Files.createFile(work.resolve("release"));
        String user = sequence("OA_USER");
        int project = Integer.parseInt(sequence("OA_PROJECT"));
        int hardware = Integer.parseInt(sequence("OA_HARDWARE"));
        for (int blocked = hardware; blocked < hardware + 4; blocked++) {
            execute("""
                    INSERT INTO t_product(product_no,name,status,create_time,update_time)
                    VALUES ('OA-H-%05d','%s 手工占号 %d','ACTIVE',UTC_TIMESTAMP(3),UTC_TIMESTAMP(3))
                    """.formatted(blocked, tag, blocked));
        }
        rows = List.of(mappedRow("N", "序列占用", "客户 N"));
        String run = start();
        awaitStatus(run, "SUCCEEDED");
        assertCounts(run, 1, 0, 0, 0);
        assertArchiveCounts("N", "1");
        assertThat(sequence("OA_USER")).isEqualTo(user);
        assertThat(sequence("OA_PROJECT")).isEqualTo(Integer.toString(project + 1));
        assertThat(sequence("OA_HARDWARE")).isEqualTo(Integer.toString(hardware + 5));
        assertThat(value("SELECT product_no FROM t_product WHERE name='" + tag + "型号N'"))
                .isEqualTo("OA-H-%05d".formatted(hardware + 4));
        String repeat = start();
        awaitStatus(repeat, "SUCCEEDED");
        assertCounts(repeat, 0, 0, 1, 0);
        assertThat(sequence("OA_USER")).isEqualTo(user);
        assertThat(sequence("OA_PROJECT")).isEqualTo(Integer.toString(project + 1));
        assertThat(sequence("OA_HARDWARE")).isEqualTo(Integer.toString(hardware + 5));
        assertThat(oaAuditCount(repeat, "OA_UPDATE")).isEqualTo("0");
        System.out.printf("V01 occupied=4 run=%s repeat=%s%n", run, repeat);
    }

    @Test
    void manualAndOaCreationShareNumbersAndPreserveReferences() throws Exception {
        String department = value("SELECT id FROM t_department WHERE dept_no='ROOT'");
        String category = value("SELECT id FROM t_dictionary_item WHERE item_code='OA_UNCLASSIFIED'");
        var user = api("POST", "/users", Map.of("displayName", "张三" + tag, "departmentId", department,
                "initialPassword", password), 200);
        String login = user.path("userNo").asText();
        assertThat(login).isEqualTo("zhangsan" + tag);
        assertThat(user.path("status").asText()).isEqualTo("ACTIVE");
        assertThat(user.path("passwordSet").asBoolean()).isTrue();
        assertThat(api("POST", "/auth/login", Map.of("userNo", login.toUpperCase(Locale.ROOT), "password", password), 200)
                .path("user").path("id")).isEqualTo(user.path("id"));

        int serial = Integer.parseInt(sequence("OA_HARDWARE"));
        var hardware = api("POST", "/products/hardware", Map.of("name", tag, "status", "ACTIVE"), 200);
        assertThat(hardware.path("productNo").asText()).isEqualTo("OA-H-%05d".formatted(serial));
        var software = api("POST", "/software-products", Map.of("name", tag, "status", "ACTIVE",
                "softwareType", "PLATFORM", "productNo", "CUSTOM"), 200);
        assertThat(software.path("productNo").asText()).isEqualTo("OA-H-%05d".formatted(serial + 1));
        var edited = api("POST", "/products/hardware/" + hardware.path("id").asText(),
                Map.of("name", tag + " edited", "productNo", "REPLACEMENT", "status", "ACTIVE",
                        "version", hardware.path("version").asText()), 200);
        assertThat(edited.path("productNo")).isEqualTo(hardware.path("productNo"));

        var project = api("POST", "/integration-projects", Map.of("name", tag, "customerTypeItemId", category,
                "projectType", "OTHER", "managerId", user.path("id").asText()), 200);
        assertThat(project.path("projectNo").asText()).matches("OA-P-[0-9]{5}");
        assertThat(project.path("managerId")).isEqualTo(user.path("id"));

        String old = "OLD-" + tag.toUpperCase(Locale.ROOT);
        execute("INSERT INTO t_legacy_archive_number(object_kind,object_id,old_no,new_serial) VALUES ('HARDWARE',"
                + hardware.path("id").asText() + ",'" + old + "'," + serial + ")");
        var imported = mappedRow("ALIAS", "关联旧产品号", "客户");
        imported.put("CHANPXH", old);
        imported.put("KEHMC", tag);
        imported.put("SHENQR", "张三" + tag);
        Files.createFile(work.resolve("release"));
        var samePinyin = mappedRow("NEXT", "新产品续号", "新客户");
        samePinyin.put("SHENQR", "章三" + tag);
        rows = List.of(imported, samePinyin);
        awaitStatus(start(), "SUCCEEDED");
        var issue = api("GET", "/issues/" + sourceIssue("ALIAS"), null, 200);
        assertThat(issue.path("productId")).isEqualTo(hardware.path("id"));
        assertThat(issue.path("integrationProjectId")).isEqualTo(project.path("id"));
        assertThat(issue.path("proposedBy")).isEqualTo(user.path("id"));
        var nextIssue = api("GET", "/issues/" + sourceIssue("NEXT"), null, 200);
        assertImportedUser(nextIssue.path("proposedBy").asText(), user.path("id").asText(), login + "2");
        assertThat(value("SELECT product_no FROM t_product WHERE name='" + tag + "型号NEXT'"))
                .isEqualTo("OA-H-%05d".formatted(serial + 2));
    }

    private void assertImportedUser(String id, String originalId, String login) throws Exception {
        assertThat(id).isNotEqualTo(originalId);
        assertThat(assertImportedUser(id).path("userNo").asText()).isEqualTo(login);
    }

    private JsonNode assertImportedUser(String id) throws Exception {
        var archive = api("GET", "/users/" + id, null, 200);
        assertThat(archive.path("status").asText()).isEqualTo("ACTIVE");
        assertThat(archive.path("departmentName").asText()).isEqualTo("研发部");
        assertThat(archive.path("directRoles").findValuesAsText("roleCode")).contains("COLLABORATOR");
        assertThat(archive.path("passwordSet").asBoolean()).isTrue();
        assertThat(login(archive.path("userNo").asText(), DEFAULT_INITIAL_PASSWORD, 200)).isNotBlank();
        return archive;
    }

    @Test
    void setPasswordRestoresLoginAndRevokesOldSessions() throws Exception {
        String id = insertUser(tag + "未设密", "ACTIVE", false);
        String path = "/users/" + id;
        String username = value("SELECT user_no FROM t_user WHERE id=" + id);
        String admin = token;
        try {
            var initial = api("GET", path, null, 200);
            assertThat(initial.path("passwordSet").asBoolean()).isFalse();
            login(username, password, 401);
            var set = api("POST", path + "/password-reset",
                    Map.of("version", initial.path("version").asText(), "newPassword", password), 200);
            assertThat(set.path("passwordSet").asBoolean()).isTrue();
            String originalSession = login(username, password, 200);

            String replacement = UUID.randomUUID().toString();
            var reset = api("POST", path + "/password-reset",
                    Map.of("version", set.path("version").asText(), "newPassword", replacement), 200);
            assertThat(reset.path("status").asText()).isEqualTo("ACTIVE");
            login(username, password, 401);
            token = originalSession;
            api("GET", "/auth/me", null, 401);
            String session = login(username, replacement, 200);
            token = session;
            api("GET", path, null, 403);
            api("POST", "/auth/activate", Map.of(), 404);

            token = admin;
            var disabled = api("POST", path + "/disable", Map.of("version", reset.path("version").asText()), 200);
            login(username, replacement, 401);
            token = session;
            api("GET", "/auth/me", null, 401);
            token = admin;
            api("POST", path + "/enable", Map.of("version", disabled.path("version").asText()), 200);

            token = login(username, replacement, 200);
            api("POST", "/auth/password", Map.of("currentPassword", replacement, "newPassword", password), 200);
            api("GET", "/auth/me", null, 401);
            login(username, replacement, 401);
            assertThat(login(username, password, 200)).isNotBlank();
        } finally {
            token = admin;
        }
    }

    @Test
    void issuesLastArchiveNumberAndRecordsExhaustionAsItemFailure() throws Exception {
        Files.createFile(work.resolve("release"));
        String previous = sequence("OA_HARDWARE");
        var first = new HashMap<>(row("LAST", "最大序号", "序列边界"));
        first.put("CHANPXH", tag + "最后一个编号");
        var overflow = new HashMap<>(row("OVER", "耗尽序号", "序列边界"));
        overflow.put("CHANPXH", tag + "超出上限");
        try {
            execute("UPDATE t_number_sequence SET next_value=99999 WHERE sequence_key='OA_HARDWARE'");
            rows = List.of(first, overflow);
            String run = start();
            awaitStatus(run, "PARTIAL_FAILED");
            assertCounts(run, 1, 0, 0, 1);
            assertThat(value("SELECT product_no FROM t_product WHERE name='" + first.get("CHANPXH") + "'"))
                    .isEqualTo("OA-H-99999");
            assertThat(sequence("OA_HARDWARE")).isEqualTo("100000");
            assertThat(value("SELECT error_code FROM t_oa_sync_failure WHERE run_id=" + run))
                    .isEqualTo("OA_ARCHIVE_SEQUENCE_EXHAUSTED");
            assertThat(value("SELECT COUNT(*) FROM t_issue WHERE issue_no='" + tag + "OVER'")).isEqualTo("0");
            System.out.printf("V01 last=99999 exhausted=OA_ARCHIVE_SEQUENCE_EXHAUSTED run=%s%n", run);
        } finally {
            execute("UPDATE t_issue SET product_id=NULL WHERE issue_no='" + tag + "LAST'");
            execute("DELETE FROM t_product WHERE product_no='OA-H-99999' AND name='" + first.get("CHANPXH") + "'");
            execute("UPDATE t_number_sequence SET next_value=" + previous + " WHERE sequence_key='OA_HARDWARE'");
        }
    }

    @Test
    void derivesNewIssueLifecycleFromArchiveAndEngineerInputs() throws Exception {
        Files.createFile(work.resolve("release"));
        var archived = mappedRow("CLOSE", "归档优先", "客户");
        archived.put("GUIDRQ", "2026/11/24 23:59:59");
        archived.put("SHIJWCRQ", "2026-11-22");
        var invalid = mappedRow("BAD", "非法归档", "客户");
        invalid.put("GUIDRQ", "2026-02-30");
        var conflict = mappedRow("DIFF", "冲突归档", "客户");
        conflict.put("GUIDRQ", "2026-11-24");
        var diff = new HashMap<>(conflict);
        diff.put("GUIDRQ", "2026-11-25");
        var ambiguous = mappedRow("AMB", "同名工程师", "客户");
        ambiguous.put("WENTCLGCS", tag + "同名工程师");
        insertUser(ambiguous.get("WENTCLGCS"), "ACTIVE", false);
        insertUser(ambiguous.get("WENTCLGCS"), "ACTIVE", false);
        rows = List.of(archived, invalid, conflict, diff, ambiguous, row("EMPTY", "缺少归档和指派", "客户"));
        String run = start();
        awaitStatus(run, "SUCCEEDED");
        assertCounts(run, 5, 0, 0, 0);
        var closed = assertLifecycle("CLOSE", "CLOSED", "2026-11-22");
        assertThat(closed.path("participants").size()).isEqualTo(2);
        closed.path("participants").forEach(person -> assertThat(person.path("role").asText()).isEqualTo("OWNER"));
        assertThat(closed.path("closedOn").asText()).isEqualTo("2026-11-24");
        assertThat(closed.path("resolvedOn").asText()).isEqualTo("2026-11-22");
        assertCloseNote("CLOSE", closed, null, "OA同步关闭日期说明：取自OA归档日期（2026-11-24）");
        var audit = assertLifecycleAudit(sourceIssue("CLOSE"), run, null, "CLOSED", null, "2026-11-22");
        assertThat(audit.path("closedOnAfter").asText()).isEqualTo("2026-11-24");
        for (String suffix : List.of("BAD", "DIFF", "EMPTY")) assertLifecycle(suffix, "UNASSIGNED", null);
        for (String suffix : List.of("BAD", "DIFF", "AMB")) assertPendingConflict(sourceIssue(suffix), "1");
        assertThat(assertLifecycle("AMB", "IN_PROGRESS", null).path("participants").isEmpty()).isTrue();
        System.out.printf("V05 lifecycle creates=5 archive-priority owners=2 run=%s%n", run);
    }

    @Test
    void replaysV2WithoutFalseConflictAndReopensBothHistoricalTerminalStates() throws Exception {
        Files.createFile(work.resolve("release"));
        var closed = mappedRow("V2C", "历史归档", "客户");
        String owner = insertUser(tag + "既有启用责任人", "ACTIVE");
        closed.put("WENTCLGCS", tag + "既有启用责任人");
        closed.put("GUIDRQ", "2026-11-24");
        var resolved = mappedRow("V2R", "历史解决", "客户");
        rows = List.of(closed, resolved);
        awaitStatus(start(), "SUCCEEDED");
        String closedId = sourceIssue("V2C"), resolvedId = sourceIssue("V2R");
        String version = issueVersion(closedId);
        execute("UPDATE t_issue_oa_source SET mapping_version=2 WHERE issue_id=" + closedId);
        assertPendingConflict(closedId, "0");
        awaitStatus(start(), "SUCCEEDED");
        assertPendingConflict(closedId, "0");
        assertThat(issueVersion(closedId)).isEqualTo(version);
        execute("UPDATE t_issue SET status='RESOLVED',resolved_on='2026-11-20' WHERE id=" + resolvedId);
        execute("UPDATE t_issue_oa_source SET mapping_version=2 WHERE issue_id=" + resolvedId);
        execute("UPDATE t_issue SET closed_on='2026-11-25' WHERE id=" + closedId);
        closed.remove("GUIDRQ");
        closed.put("WENTCLGCS", tag + "新工程师");
        String resolvedVersion = issueVersion(resolvedId);
        String replay = start();
        awaitStatus(replay, "SUCCEEDED");
        assertCounts(replay, 0, 2, 0, 0);
        var reopened = assertLifecycle("V2C", "IN_PROGRESS", null);
        assertThat(reopened.path("closedOn").asText()).isEqualTo("2026-11-25");
        assertCloseNote("V2C", reopened, null, null);
        assertThat(reopened.path("participants").size()).isOne();
        String replacement = reopened.path("participants").get(0).path("userId").asText();
        assertThat(replacement).isNotEqualTo(owner);
        assertThat(assertImportedUser(replacement).path("displayName").asText()).isEqualTo(closed.get("WENTCLGCS"));
        assertThat(assertLifecycle("V2R", "IN_PROGRESS", null).path("resolvedOn").isNull()).isTrue();
        assertThat(Long.parseLong(issueVersion(closedId))).isEqualTo(Long.parseLong(version) + 1);
        assertThat(Long.parseLong(issueVersion(resolvedId))).isEqualTo(Long.parseLong(resolvedVersion) + 1);
        var audit = assertLifecycleAudit(closedId, replay, "CLOSED", "IN_PROGRESS", "2026-11-30", null);
        assertThat(audit.path("closedOnAfter").asText()).isEqualTo("2026-11-25");
        assertLifecycleAudit(resolvedId, replay, "RESOLVED", "IN_PROGRESS", null, null);
        var reviewed = List.of(issueVersion(closedId), issueVersion(resolvedId));
        String repeat = start();
        awaitStatus(repeat, "SUCCEEDED");
        assertCounts(repeat, 0, 0, 2, 0);
        assertThat(List.of(issueVersion(closedId), issueVersion(resolvedId))).isEqualTo(reviewed);
        System.out.printf("V05 v2 reopen=%s repeat=%s%n", replay, repeat);
    }

    @Test
    void upgradesV3ExpectedDateOnceAndPreservesLaterManualOrFrozenValues() throws Exception {
        Files.createFile(work.resolve("release"));
        var editable = mappedRow("V3E", "历史处理中", "历史客户A");
        var terminal = mappedRow("V3C", "历史已关闭", "历史客户B");
        for (var row : List.of(editable, terminal)) row.put("YUJWCRQ", "2026-12-05");
        terminal.put("GUIDRQ", "2026-11-25");
        terminal.put("LIUCZT", "已归档");
        rows = List.of(editable, terminal);
        awaitStatus(start(), "SUCCEEDED");
        var ids = List.of(sourceIssue("V3E"), sourceIssue("V3C"));
        for (String id : ids) setV3ExpectedDateBaseline(id);
        String upgrade = start();
        awaitStatus(upgrade, "SUCCEEDED");
        assertCounts(upgrade, 0, 2, 0, 0);
        String editableId = ids.get(0), terminalId = ids.get(1);
        assertThat(assertLifecycle("V3E", "IN_PROGRESS", null).path("expectedCompletionDate").asText()).isEqualTo("2026-12-05");
        assertThat(assertLifecycle("V3C", "CLOSED", OA_EXPECTED).path("expectedCompletionDate").asText()).isEqualTo(OA_EXPECTED);
        for (String id : ids) {
            assertPendingConflict(id, "0");
            assertThat(value("SELECT mapping_values->>'$.fields.expectedCompletionDate' FROM t_issue_oa_source WHERE issue_id=" + id))
                    .isEqualTo("2026-12-05");
        }
        var versions = List.of(issueVersion(editableId), issueVersion(terminalId));
        String repeat = start();
        awaitStatus(repeat, "SUCCEEDED");
        assertCounts(repeat, 0, 0, 2, 0);
        assertThat(List.of(issueVersion(editableId), issueVersion(terminalId))).isEqualTo(versions);
        rejectIssueEdit(editableId, Map.of("version", versions.get(0), "expectedCompletionDate", MANUAL_EXPECTED));
        execute("UPDATE t_issue SET expected_completion_date='2026-12-07',version=version+1 WHERE id=" + editableId);
        terminal.put("YUJWCRQ", "2026-12-09");
        String manualVersion = issueVersion(editableId);
        String changed = start();
        awaitStatus(changed, "SUCCEEDED");
        assertCounts(changed, 0, 2, 0, 0);
        assertPendingConflict(editableId, "1");
        assertThat(value("SELECT expected_completion_date FROM t_issue WHERE id=" + editableId)).isEqualTo("2026-12-07");
        var changedTerminal = assertLifecycle("V3C", "CLOSED", "2026-12-09");
        assertThat(changedTerminal.path("expectedCompletionDate").asText()).isEqualTo(OA_EXPECTED);
        assertThat(changedTerminal.path("closedOn").asText()).isEqualTo("2026-11-25");
        assertThat(issueVersion(editableId)).isEqualTo(manualVersion);
        assertThat(Long.parseLong(issueVersion(terminalId))).isEqualTo(Long.parseLong(versions.get(1)) + 1);
        System.out.printf("V02 expected date v3 upgrade=%s repeat=%s manual-and-frozen=%s%n", upgrade, repeat, changed);
    }

    @Test
    void skipsExpectedDateWithoutEngineerAndFillsOnlyEligibleDatesAfterOaAssignment() throws Exception {
        Files.createFile(work.resolve("release"));
        var automatic = expectedRow("AUTO", false);
        var manual = expectedRow("MANUAL", false);
        var assigned = expectedRow("ASSIGNED", false);
        var terminal = expectedRow("TERMINAL", false);
        terminal.put("GUIDRQ", "2026-11-25");
        var reopening = expectedRow("REOPEN", false);
        reopening.put("GUIDRQ", "2026-11-25");
        rows = List.of(automatic, manual, assigned, terminal, reopening);
        String initial = start();
        awaitStatus(initial, "SUCCEEDED");
        for (String suffix : List.of("AUTO", "MANUAL", "ASSIGNED", "TERMINAL", "REOPEN")) {
            var issue = api("GET", "/issues/" + sourceIssue(suffix), null, 200);
            assertThat(issue.path("requiredCompletionDate").asText()).isEqualTo("2026-11-30");
            assertThat(issue.path("expectedCompletionDate").isNull()).isTrue();
        }
        String manualId = sourceIssue("MANUAL"), assignedId = sourceIssue("ASSIGNED");
        rejectIssueEdit(manualId, Map.of("version", issueVersion(manualId), "expectedCompletionDate", MANUAL_EXPECTED));
        execute("UPDATE t_issue SET expected_completion_date='2026-12-07',version=version+1 WHERE id=" + manualId);
        legacyAssignment(assignedId, value("SELECT id FROM t_user WHERE user_no='" + account + "'"));
        String repeat = start();
        awaitStatus(repeat, "SUCCEEDED");
        assertCounts(repeat, 0, 1, 4, 0);
        assertPendingConflict(manualId, "1");
        assertExpectedDate("ASSIGNED", null);
        for (var item : List.of(automatic, manual, terminal, reopening)) {
            item.put("WENTCLGCS", tag + "工程师" + item.get("DANH"));
        }
        reopening.remove("GUIDRQ");
        String changed = start();
        awaitStatus(changed, "SUCCEEDED");
        assertExpectedDate("AUTO", OA_EXPECTED);
        assertExpectedDate("MANUAL", MANUAL_EXPECTED);
        assertPendingConflict(manualId, "1");
        assertThat(assertLifecycle("TERMINAL", "CLOSED", OA_EXPECTED).path("expectedCompletionDate").isNull()).isTrue();
        var reopened = assertLifecycle("REOPEN", "IN_PROGRESS", null);
        assertThat(reopened.path("expectedCompletionDate").asText()).isEqualTo(OA_EXPECTED);
        assertThat(reopened.path("closedOn").asText()).isEqualTo("2026-11-25");
        assertCloseNote("REOPEN", reopened, null, null);
        System.out.printf("V03 OA empty engineer initial=%s repeat=%s assigned=%s%n", initial, repeat, changed);
    }

    @Test
    void replaysMissedMappingsAndKeepsOriginalFetchTimeAndManualLifecycle() throws Exception {
        Files.createFile(work.resolve("release"));
        var archived = expectedRow("ARCHIVED", false);
        archived.put("GUIDRQ", "2026-11-25");
        var cleared = expectedRow("CLEARED", false);
        var closed = expectedRow("CLOSED", true);
        rows = List.of(expectedRow("UNASSIGNED", false), expectedRow("ASSIGNED", false), archived,
                expectedRow("MANUAL", false), cleared, expectedRow("ENGINEER", true), closed);
        awaitStatus(start(), "SUCCEEDED");
        String assigned = sourceIssue("ASSIGNED"), closedId = sourceIssue("CLOSED");
        legacyAssignment(assigned, value("SELECT id FROM t_user WHERE user_no='" + account + "'"));
        editLifecycle("CLOSED", "CLOSED");
        String closedState = lifecycleState(closedId);
        downgradeExpected("UNASSIGNED", 3, "2026-11-30", "2026-11-30");
        for (String suffix : List.of("ASSIGNED", "ARCHIVED", "ENGINEER")) {
            downgradeExpected(suffix, 4, OA_EXPECTED, OA_EXPECTED);
        }
        downgradeExpected("CLOSED", 5, OA_EXPECTED, OA_EXPECTED);
        downgradeExpected("MANUAL", 4, OA_EXPECTED, MANUAL_EXPECTED);
        downgradeExpected("CLEARED", 4, OA_EXPECTED, null);
        var live = expectedRow("LIVE", true);
        rows = List.of(live);
        String replay = startBlockedReplay("UNASSIGNED", 8);
        awaitStatus(replay, "SUCCEEDED");
        assertCounts(replay, 1, 7, 0, 0);
        for (String suffix : List.of("UNASSIGNED", "ASSIGNED", "ARCHIVED", "CLEARED")) {
            assertReplayedExpected(suffix, null, null, "0");
        }
        assertReplayedExpected("MANUAL", MANUAL_EXPECTED, OA_EXPECTED, "1");
        assertReplayedExpected("ENGINEER", OA_EXPECTED, OA_EXPECTED, "0");
        assertReplayedExpected("CLOSED", OA_EXPECTED, OA_EXPECTED, "0");
        assertThat(lifecycleState(closedId)).isEqualTo(closedState);
        String repeat = start();
        awaitStatus(repeat, "SUCCEEDED");
        assertCounts(repeat, 0, 0, 1, 0);
        cleared.put("WENTCLGCS", tag + "新工程师");
        cleared.put("YUJWCRQ", "2026-12-10");
        rows = List.of(cleared);
        String refilled = start();
        awaitStatus(refilled, "SUCCEEDED");
        assertExpectedDate("CLEARED", "2026-12-10");
        assertPendingConflict(sourceIssue("CLEARED"), "0");
        System.out.printf("V04 local replay=%s repeat=%s refilled=%s%n", replay, repeat, refilled);
    }

    @Test
    void protectsManualLifecycleDuringOlderLocalReplayAndMatchingV4LiveUpgrade() throws Exception {
        Files.createFile(work.resolve("release"));
        var statuses = List.of("CLOSED", "RESOLVED", "UNASSIGNED");
        var oldRows = statuses.stream().map(status -> expectedRow(status, true)).toList();
        rows = oldRows;
        awaitStatus(start(), "SUCCEEDED");
        var preserved = new HashMap<String, String>();
        for (String status : statuses) {
            editLifecycle(status, status);
            setManualDescription(sourceIssue(status), "保留人工说明 " + status);
            preserved.put(status, lifecycleState(sourceIssue(status)));
            downgradeExpected(status, 3, OA_EXPECTED, OA_EXPECTED);
        }
        rows = List.of();
        String replay = start();
        awaitStatus(replay, "SUCCEEDED");
        assertCounts(replay, 0, 3, 0, 0);
        for (String status : statuses) {
            assertThat(lifecycleState(sourceIssue(status))).isEqualTo(preserved.get(status));
            downgradeExpected(status, 4, OA_EXPECTED, OA_EXPECTED);
        }
        rows = oldRows;
        String live = start();
        awaitStatus(live, "SUCCEEDED");
        assertCounts(live, 0, 3, 0, 0);
        for (String status : statuses) {
            assertThat(lifecycleState(sourceIssue(status))).isEqualTo(preserved.get(status));
        }
    }

    @Test
    void updatesOaResolutionAndKeepsHistoricalLifecycleWhenArchiveIsInvalid() throws Exception {
        Files.createFile(work.resolve("release"));
        var resolved = mappedRow("RES", "OA 已解决", "历史客户A");
        var archived = mappedRow("ARC", "OA 已归档", "历史客户B");
        archived.put("GUIDRQ", "2026-11-26");
        archived.put("LIUCZT", "已归档");
        rows = List.of(resolved, archived);
        awaitStatus(start(), "SUCCEEDED");
        String resolvedId = sourceIssue("RES"), archivedId = sourceIssue("ARC");
        execute("UPDATE t_issue_oa_source SET mapping_version=3 WHERE issue_id=" + resolvedId);
        resolved.put("SHIJWCRQ", "2026-11-24");
        archived.put("SHIJWCRQ", "2026-11-24");
        archived.put("GUIDRQ", "2026-02-30");
        String replay = start();
        awaitStatus(replay, "SUCCEEDED");
        assertCounts(replay, 0, 2, 0, 0);
        var detail = assertLifecycle("RES", "RESOLVED", "2026-11-24");
        assertThat(detail.path("resolvedOn").asText()).isEqualTo("2026-11-24");
        assertThat(detail.path("expectedCompletionDate").asText()).isEqualTo("2026-11-30");
        assertThat(detail.path("participants").size()).isEqualTo(2);
        assertThat(detail.path("resolvedBy").isNull()).isTrue();
        assertPendingConflict(resolvedId, "0");
        var stillArchived = assertLifecycle("ARC", "CLOSED", "2026-11-30");
        assertThat(stillArchived.path("resolvedOn").isNull()).isTrue();
        assertThat(stillArchived.path("closedOn").asText()).isEqualTo("2026-11-26");
        assertCloseNote("ARC", stillArchived, null, "OA同步关闭日期说明：取自OA归档日期（2026-11-26）");
        assertPendingConflict(archivedId, "1");
        System.out.printf("V02 OA resolved and invalid archive replay=%s%n", replay);
    }

    @Test
    void syncsActualCompletionAndArchiveDatesInV6() throws Exception {
        Files.createFile(work.resolve("release"));
        var resolved = dateRow("V6ACT", Map.of("LIUCZT", "未归档", "GUIDRQ", "", "SHIJWCRQ", "2026-12-04",
                "YUJWCRQ", "2026-12-03", "YUJJCRQ", "2026-12-02"));
        rows = List.of(resolved);
        awaitStatus(start(), "SUCCEEDED");
        var detail = assertLifecycle("V6ACT", "RESOLVED", "2026-12-04");
        assertThat(detail.path("resolvedOn").asText()).isEqualTo("2026-12-04");
        assertThat(detail.path("closedOn").isNull()).isTrue();
        assertCloseNote("V6ACT", detail, null, null);

        resolved.put("GUIDRQ", "2026-12-06");
        var dated = dateRow("V6ARC", Map.of("LIUCZT", "未归档", "GUIDRQ", "2026-12-06", "YUJWCRQ", "2026-12-03"));
        var anotherArchiveStatus = new HashMap<>(dated);
        anotherArchiveStatus.put("LIUCZT", "已归档");
        rows = List.of(resolved, dated, anotherArchiveStatus);
        String archived = start();
        awaitStatus(archived, "SUCCEEDED");
        assertCounts(archived, 1, 1, 0, 0);
        String note = "OA同步关闭日期说明：取自OA归档日期（2026-12-06）";
        assertArchivedDates("V6ACT", "2026-12-04", "2026-12-06", note);
        assertArchivedDates("V6ARC", "2026-12-03", "2026-12-06", note);
        System.out.printf("V01 v6 OA completion and archive run=%s%n", archived);
    }

    @Test
    void fallsBackToTheFirstLegalCompletionOrApplicationDate() throws Exception {
        Files.createFile(work.resolve("release"));
        var actual = dateRow("V6F1", Map.of("SHIJWCRQ", "2026-12-04", "YUJWCRQ", "2026-12-03"));
        var expected = dateRow("V6F2", Map.of("YUJWCRQ", "2026-12-03", "YUJJCRQ", "2026-12-02"));
        var required = dateRow("V6F3", Map.of("YUJJCRQ", "2026-12-02"));
        var proposed = dateRow("V6F4", Map.of("SHENQRQ", "2026-12-01", "WENTCLGCS", tag + "工程师"));
        rows = List.of(actual, expected, required, proposed);
        String run = start();
        awaitStatus(run, "SUCCEEDED");
        assertCounts(run, 4, 0, 0, 0);
        String prefix = "OA同步关闭日期说明：OA无归档日期，取自OA";
        assertArchivedDates("V6F1", "2026-12-04", "2026-12-04", prefix + "实际完成日期（2026-12-04）");
        assertArchivedDates("V6F2", "2026-12-03", "2026-12-03", prefix + "预计完成日期（2026-12-03）");
        assertArchivedDates("V6F3", "2026-12-02", "2026-12-02", prefix + "要求完成日期（2026-12-02）");
        assertArchivedDates("V6F4", null, "2026-12-01", prefix + "申请日期（2026-12-01）");
        System.out.printf("V02/V03 v6 archive fallbacks run=%s%n", run);
    }

    @Test
    void preservesManualCloseNoteDuringV5ReplayAndRemovesOnlySystemNoteOnReopen() throws Exception {
        Files.createFile(work.resolve("release"));
        var input = dateRow("V6NOTE", Map.of("GUIDRQ", "2026-12-06", "YUJWCRQ", "2026-12-03"));
        rows = List.of(input);
        awaitStatus(start(), "SUCCEEDED");
        String issue = sourceIssue("V6NOTE");
        String manual = "OA同步关闭日期说明：已电话核实";
        String system = "OA同步关闭日期说明：取自OA归档日期（2026-12-06）";
        setManualDescription(issue, manual);
        execute("UPDATE t_issue SET actual_completion_date='2026-12-06',closed_on=NULL WHERE id=" + issue);
        execute("UPDATE t_issue_oa_source SET mapping_version=5,synced_at='" + OLD_SYNC_TIME
                + "',mapping_values=JSON_REMOVE(mapping_values,'$.closeNote') WHERE issue_id=" + issue);

        rows = List.of();
        String replay = start();
        var finished = awaitStatus(replay, "SUCCEEDED");
        assertThat(finished.path("rawRowCount").asInt()).isZero();
        assertCounts(replay, 0, 1, 0, 0);
        assertThat(value("SELECT synced_at FROM t_issue_oa_source WHERE issue_id=" + issue)).isEqualTo(OLD_SYNC_TIME);
        assertPreservedNotes(manual, system);

        input.remove("GUIDRQ");
        input.put("LIUCZT", "未归档");
        rows = List.of(input);
        awaitStatus(start(), "SUCCEEDED");
        assertPreservedNotes(manual, system);

        input.put("WENTCLGCS", tag + "重开工程师");
        String reopen = start();
        awaitStatus(reopen, "SUCCEEDED");
        var reopened = assertLifecycle("V6NOTE", "IN_PROGRESS", null);
        assertThat(reopened.path("closedOn").asText()).isEqualTo("2026-12-06");
        assertCloseNote("V6NOTE", reopened, manual, null);
        System.out.printf("V03/V04 v5 replay=%s precise close-note removal=%s%n", replay, reopen);
    }

    private Map<String, String> dateRow(String suffix, Map<String, String> dates) {
        var input = new HashMap<>(row(suffix, "OA 日期验收 " + suffix, "客户" + suffix));
        input.put("LIUCZT", "已归档");
        input.put("SHENQR", tag + "申请人" + suffix);
        input.put("SHENQRQ", "2026-12-01");
        input.putAll(dates);
        return input;
    }

    private void assertArchivedDates(String suffix, String actual, String closed, String closeNote) throws Exception {
        var detail = assertLifecycle(suffix, "CLOSED", actual);
        assertThat(detail.path("closedOn").asText()).isEqualTo(closed);
        assertCloseNote(suffix, detail, null, closeNote);
        assertPendingConflict(sourceIssue(suffix), "0");
    }

    private void assertPreservedNotes(String manual, String system) throws Exception {
        var detail = assertLifecycle("V6NOTE", "CLOSED", "2026-12-03");
        assertThat(detail.path("closedOn").asText()).isEqualTo("2026-12-06");
        assertCloseNote("V6NOTE", detail, manual, system);
        assertPendingConflict(sourceIssue("V6NOTE"), "0");
    }

    @Test
    void keepsProductPendingUntilAnEffectiveManualLinkExists() throws Exception {
        Files.createFile(work.resolve("release"));
        try (var insert = db.prepareStatement("""
                INSERT INTO t_product(product_no,name,status,create_time,update_time)
                VALUES (?,?,'ACTIVE',UTC_TIMESTAMP(3),UTC_TIMESTAMP(3))
                """)) {
            for (String suffix : List.of("自动", "人工", "停用")) {
                insert.setString(1, tag + suffix);
                insert.setString(2, tag + suffix);
                insert.executeUpdate();
            }
        }
        execute("UPDATE t_product SET status='DISABLED' WHERE product_no='" + tag + "停用'");
        var input = new HashMap<>(row("P", "产品待维护验收", "客户"));
        input.put("CHANPXH", tag + "自动");
        rows = List.of(input);
        awaitStatus(start(), "SUCCEEDED");
        String issue = value("SELECT issue_id FROM t_issue_oa_source WHERE danh='" + tag + "P'");
        String query = "SELECT pending_product FROM t_issue_oa_source WHERE issue_id=" + issue;
        assertThat(value(query)).isEqualTo("0");
        input.put("CHANPXH", tag + "停用");
        awaitStatus(start(), "SUCCEEDED");
        assertThat(value(query)).isEqualTo("1");
        String versionQuery = "SELECT version FROM t_issue WHERE id=" + issue;
        var clear = JSON.createObjectNode().put("version", value(versionQuery)).putNull("productId");
        rejectIssueEdit(issue, clear);
        execute("UPDATE t_issue SET product_id=NULL,version=version+1 WHERE id=" + issue);
        legacyFlag(issue, "productConfirmed");
        input.put("XIANGXMS", "来源修订");
        awaitStatus(start(), "SUCCEEDED");
        assertThat(value(query)).isEqualTo("1");
        String manual = value("SELECT id FROM t_product WHERE product_no='" + tag + "人工'");
        rejectIssueEdit(issue, Map.of("version", value(versionQuery), "productId", manual));
        execute("UPDATE t_issue SET product_id=" + manual + ",version=version+1 WHERE id=" + issue);
        execute("UPDATE t_issue_oa_source SET pending_product=0 WHERE issue_id=" + issue);
        assertThat(value(query)).isEqualTo("0");
        input.put("XIANGXMS", "第二次来源修订");
        awaitStatus(start(), "SUCCEEDED");
        assertThat(value(query)).isEqualTo("0");
        assertThat(value("SELECT product_id FROM t_issue WHERE id=" + issue)).isEqualTo(manual);
    }

    @Test
    void reusesNormalizedPeopleAndProjectsAndLinksTheHardwareOfAModel() throws Exception {
        Files.createFile(work.resolve("release"));
        String person = insertUser("Ａ" + tag + "　　申请人", "ACTIVE", false);
        String oldNumber = "OA-U-" + HexFormat.of().withUpperCase().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(("A" + tag + " 申请人").getBytes(StandardCharsets.UTF_8))).substring(0, 59);
        execute("UPDATE t_user SET user_no='" + oldNumber + "' WHERE id=" + person);
        String projectNo = tag.toUpperCase(Locale.ROOT) + "-PROJECT";
        execute("""
                INSERT INTO t_integration_project(project_no,name,customer_type_item_id,project_type,status,create_time,update_time)
                SELECT '%s','Ａ%s　　项目',i.id,'OTHER','NOT_STARTED',UTC_TIMESTAMP(3),UTC_TIMESTAMP(3)
                FROM t_dictionary_item i JOIN t_dictionary d ON d.id=i.dictionary_id
                WHERE d.dict_code='CUSTOMER_TYPE' AND i.item_code='OA_UNCLASSIFIED'
                """.formatted(projectNo, tag));
        String project = value("SELECT id FROM t_integration_project WHERE project_no='" + projectNo + "'");
        execute("INSERT INTO t_product(product_no,name,status,create_time,update_time) VALUES ('" + tag
                + "HW','设备所属硬件','ACTIVE',UTC_TIMESTAMP(3),UTC_TIMESTAMP(3))");
        String product = value("SELECT id FROM t_product WHERE product_no='" + tag + "HW'");
        execute("""
                INSERT INTO t_device_model(product_id,name,model_no,status,create_time,update_time)
                VALUES (%s,'设备','Ａ%s　型号','UNRELEASED',UTC_TIMESTAMP(3),UTC_TIMESTAMP(3))
                """.formatted(product, tag));
        var input = mappedRow("MATCH", "匹配现有档案", "客户");
        input.put("SHENQR", "A" + tag + " 申请人");
        input.put("KEHMC", "A" + tag + " 项目");
        input.put("CHANPXH", "A" + tag + " 型号");
        rows = List.of(input);
        awaitStatus(start(), "SUCCEEDED");
        var detail = api("GET", "/issues/" + sourceIssue("MATCH"), null, 200);
        assertThat(detail.path("proposedBy").asText()).isEqualTo(person);
        assertThat(detail.path("integrationProjectId").asText()).isEqualTo(project);
        assertThat(detail.path("productId").asText()).isEqualTo(product);
        assertThat(detail.path("deviceModelId").isNull()).isTrue();
        assertThat(value("SELECT user_no FROM t_user WHERE id=" + person)).isEqualTo(oldNumber);
    }

    @Test
    void matchesProjectNamesBeforeAliasesAndCleansNewCustomerProjects() throws Exception {
        Files.createFile(work.resolve("release"));
        String exactName = tag + "深大图书馆";
        String sharedAlias = tag + "共有别名";
        var main = createCustomerProject(tag + "深圳大学图书馆", "Ａ" + tag + "　 North  Library|" + exactName + "｜" + sharedAlias);
        var exact = createCustomerProject(exactName, sharedAlias);
        String invalid = " |｜　| ";
        String cleanName = tag + "新客户图书馆";
        rows = List.of(customerRow("ALIAS1", "A" + tag + " North Library"),
                customerRow("ALIAS2", "Ａ" + tag + "　 North　Library"),
                customerRow("EXACT", exactName), customerRow("AMBIGUOUS", sharedAlias),
                customerRow("INVALID", invalid), customerRow("NEW", " " + tag + "新|客户｜图书馆 "),
                customerRow("NEWAGAIN", cleanName));

        long serial = Long.parseLong(sequence("OA_PROJECT"));
        String run = start();
        awaitStatus(run, "SUCCEEDED");
        assertCounts(run, 7, 0, 0, 0);
        assertCustomerMatch("ALIAS1", main.path("id").asText());
        assertCustomerMatch("ALIAS2", main.path("id").asText());
        assertCustomerMatch("EXACT", exact.path("id").asText());
        assertCustomerMatch("AMBIGUOUS", null);
        assertCustomerMatch("INVALID", null);
        String created = linkedCustomerProject("NEW");
        assertThat(created).isNotBlank();
        assertCustomerMatch("NEW", created);
        assertCustomerMatch("NEWAGAIN", created);
        var project = api("GET", "/integration-projects/" + created, null, 200);
        assertThat(project.path("name").asText()).isEqualTo(cleanName);
        assertThat(project.path("oaCustomerNames").asText()).isEqualTo(cleanName);
        assertThat(Long.parseLong(sequence("OA_PROJECT"))).isEqualTo(serial + 1);
    }

    @Test
    void picksUpAnAliasAddedAfterTheBatchProjectCacheWasBuilt() throws Exception {
        String warmName = tag + "缓存预热";
        String changedName = tag + "批次内更新项目";
        var warm = createCustomerProject(warmName, "");
        var changed = createCustomerProject(changedName, tag + "初始别名");
        String alias = "A" + tag + " 批次别名";
        rows = List.of(customerRow("WARM", warmName), customerRow("AFTER", alias));
        long serial = Long.parseLong(sequence("OA_PROJECT"));

        installBlock("WARM");
        Files.createFile(work.resolve("release"));
        String run = start();
        try {
            waitFor("first project lookup completed within OA batch", this::enteredGate);
            var update = customerProjectInput(changedName, "Ａ" + tag + "　　批次别名");
            update.put("version", changed.path("version").asText());
            api("POST", "/integration-projects/" + changed.path("id").asText(), update, 200);
        } finally {
            value("SELECT RELEASE_LOCK('" + tag + "')");
        }

        awaitStatus(run, "SUCCEEDED");
        assertCounts(run, 2, 0, 0, 0);
        assertCustomerMatch("WARM", warm.path("id").asText());
        assertCustomerMatch("AFTER", changed.path("id").asText());
        assertThat(Long.parseLong(sequence("OA_PROJECT"))).isEqualTo(serial);
    }

    private JsonNode createCustomerProject(String name, String aliases) throws Exception {
        return api("POST", "/integration-projects", customerProjectInput(name, aliases), 200);
    }

    private ObjectNode customerProjectInput(String name, String aliases) throws Exception {
        String category = value("SELECT id FROM t_dictionary_item WHERE item_code='OA_UNCLASSIFIED'");
        return JSON.createObjectNode().put("name", name).put("oaCustomerNames", aliases)
                .put("customerTypeItemId", category).put("projectType", "OTHER");
    }

    private Map<String, String> customerRow(String suffix, String customer) {
        return Map.of("DANH", tag + suffix, "XIANGXMS", "客户归集验收 " + suffix, "KEHMC", customer, "RENWULX", "问题");
    }

    private String linkedCustomerProject(String suffix) throws Exception {
        return value("SELECT integration_project_id FROM t_issue WHERE id=" + sourceIssue(suffix));
    }

    private void assertCustomerMatch(String suffix, String projectId) throws Exception {
        assertThat(linkedCustomerProject(suffix)).as("project linked from " + suffix).isEqualTo(projectId);
        assertThat(value("SELECT pending_customer FROM t_issue_oa_source WHERE issue_id=" + sourceIssue(suffix)))
                .as("customer status for " + suffix).isEqualTo(projectId == null ? "1" : "0");
    }

    @Test
    void replaysV5AndOnlyRenumbersResolvedIssues() throws Exception {
        Files.createFile(work.resolve("release"));
        var editable = mappedRow("V5", "历史描述", "历史客户");
        var resolved = mappedRow("V5R", "历史已解决", "历史客户");
        var closed = mappedRow("V5C", "历史已关闭", "历史客户");
        resolved.remove("WENTCLGCS");
        closed.remove("WENTCLGCS");
        rows = List.of(editable, resolved, closed);
        awaitStatus(start(), "SUCCEEDED");
        String editId = sourceIssue("V5"), resolvedId = sourceIssue("V5R"), closedId = sourceIssue("V5C");
        simulateV5(editId, "V5", "UNASSIGNED");
        simulateV5(resolvedId, "V5R", "RESOLVED");
        simulateV5(closedId, "V5C", "CLOSED");
        String frozen = resolvedBusiness(resolvedId) + resolvedBusiness(closedId);
        long resolvedVersion = Long.parseLong(issueVersion(resolvedId));
        token = loginAnotherAdmin();
        String sequence = sequence("ISSUE");
        String replay = start();
        awaitStatus(replay, "SUCCEEDED");
        assertCounts(replay, 0, 3, 0, 0);
        var detail = api("GET", "/issues/" + editId, null, 200);
        assertThat(detail.path("issueNo").asText()).isEqualTo(tag + "V5");
        assertThat(detail.path("proposerName").asText()).isEqualTo(tag + "申请人V5");
        assertThat(detail.path("proposedOn").asText()).isEqualTo("2026-11-18");
        assertThat(detail.path("customIntegrationType").asText()).isEqualTo("协议对接");
        assertThat(value("SELECT issue_no FROM t_issue WHERE id=" + resolvedId)).isEqualTo(tag + "V5R");
        assertThat(value("SELECT issue_no FROM t_issue WHERE id=" + closedId)).isEqualTo(tag + "V5C");
        assertThat(resolvedBusiness(resolvedId) + resolvedBusiness(closedId)).isEqualTo(frozen);
        assertThat(Long.parseLong(issueVersion(resolvedId))).isEqualTo(resolvedVersion + 1);
        var versions = List.of(issueVersion(editId), issueVersion(resolvedId), issueVersion(closedId));
        String repeat = start();
        awaitStatus(repeat, "SUCCEEDED");
        assertCounts(repeat, 0, 0, 3, 0);
        assertThat(List.of(issueVersion(editId), issueVersion(resolvedId), issueVersion(closedId))).isEqualTo(versions);
        assertThat(sequence("ISSUE")).isEqualTo(sequence);
        System.out.printf("V02 history replay=%s repeat=%s%n", replay, repeat);
    }

    @Test
    void replacesUnconfirmedOwnersAndPreservesValidFieldsDuringReplay() throws Exception {
        Files.createFile(work.resolve("release"));
        var input = mappedRow("OWNER", "工程师验收", "客户");
        insertUser(tag + "工程师甲OWNER", "ACTIVE");
        rows = List.of(input);
        awaitStatus(start(), "SUCCEEDED");
        String issue = sourceIssue("OWNER");
        execute("UPDATE t_issue SET status='IN_PROGRESS' WHERE id=" + issue);
        String replacement = tag + "候选工程师";
        input.put("WENTCLGCS", replacement);
        input.put("DINGZHIDJLX", "长".repeat(121));
        input.put("YUJJCRQ", "2026/02/30 10:00");
        awaitStatus(start(), "SUCCEEDED");
        var detail = api("GET", "/issues/" + issue, null, 200);
        assertThat(detail.path("participants").size()).isOne();
        String newOwner = detail.path("participants").get(0).path("userId").asText();
        assertThat(assertImportedUser(newOwner).path("displayName").asText()).isEqualTo(replacement);
        assertThat(detail.path("customIntegrationType").asText()).isEqualTo("协议对接");
        assertThat(detail.path("requiredCompletionDate").asText()).isEqualTo("2026-11-30");
        assertPendingConflict(issue, "1");
    }

    @Test
    void autoArchivesBothOwnersAndReplacesTheUnconfirmedAssignment() throws Exception {
        Files.createFile(work.resolve("release"));
        var input = mappedRow("REASSIGN", "自动改派验收", "客户");
        String original = tag + "原责任人";
        String replacement = tag + "新责任人";
        input.put("WENTCLGCS", original);
        rows = List.of(input);
        awaitStatus(start(), "SUCCEEDED");
        String issue = sourceIssue("REASSIGN");
        String originalId = assertSingleImportedOwner(issue, original);
        assertPendingConflict(issue, "0");
        long people = Long.parseLong(value("SELECT COUNT(*) FROM t_user"));

        input.put("WENTCLGCS", replacement);
        String run = start();
        awaitStatus(run, "SUCCEEDED");
        assertCounts(run, 0, 1, 0, 0);
        assertThat(assertSingleImportedOwner(issue, replacement)).isNotEqualTo(originalId);
        assertThat(Long.parseLong(value("SELECT COUNT(*) FROM t_user"))).isEqualTo(people + 1);
        assertPendingConflict(issue, "0");
    }

    private String assertSingleImportedOwner(String issue, String name) throws Exception {
        var people = api("GET", "/issues/" + issue, null, 200).path("participants");
        assertThat(people.size()).isOne();
        String id = people.get(0).path("userId").asText();
        assertThat(assertImportedUser(id).path("displayName").asText()).isEqualTo(name);
        return id;
    }

    @Test
    void manuallyAssignedOwnersStayConfirmedOnLaterImports() throws Exception {
        Files.createFile(work.resolve("release"));
        var input = mappedRow("ASSIGN", "分派验收", "客户");
        input.remove("WENTCLGCS");
        rows = List.of(input);
        awaitStatus(start(), "SUCCEEDED");
        String issue = sourceIssue("ASSIGN");
        String actor = value("SELECT id FROM t_user WHERE user_no='" + account + "'");
        var assigned = legacyAssignment(issue, actor);
        assertThat(assigned.path("participants").get(0).path("userId").asText()).isEqualTo(actor);
        input.put("WENTCLGCS", tag + "另一位启用工程师");
        insertUser(tag + "另一位启用工程师", "ACTIVE");
        awaitStatus(start(), "SUCCEEDED");
        var detail = api("GET", "/issues/" + issue, null, 200);
        assertThat(detail.path("participants").size()).isOne();
        assertThat(detail.path("participants").get(0).path("userId").asText()).isEqualTo(actor);
        assertPendingConflict(issue, "1");
    }

    @Test
    void terminalPersistenceRetriesWithoutAnyResultReadAndKeepsTheSlot() throws Exception {
        trigger = "oa_it_" + tag;
        execute("CREATE TRIGGER " + trigger + " BEFORE UPDATE ON t_oa_sync_run FOR EACH ROW BEGIN "
                + "IF NEW.finished_at IS NOT NULL THEN DO GET_LOCK('" + tag + "entered',0); "
                + "SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='retry terminal'; END IF; END");
        String id = start();
        Files.createFile(work.resolve("release"));
        waitFor("first failed completion", this::enteredGate);
        assertThat(api("GET", "/oa-sync/runs/latest", null, 200).path("runId").asText()).isEqualTo(id);
        assertThat(api("GET", "/oa-sync/runs/" + id, null, 200).path("finishedAt").isNull()).isTrue();
        var same = api("POST", "/oa-sync/runs", null, 202);
        assertThat(same.path("reused").asBoolean()).isTrue();
        assertThat(same.path("runId").asText()).isEqualTo(id);
        removeTrigger();
        // awaitStatus polls the database first, without touching either GET endpoint.
        awaitStatus(id, "SUCCEEDED");
        assertThat(requestedDates).hasSize(1);
    }

    @Test
    void appliesStartDateOnlyToItsBatchAndPreservesRunningSnapshot() throws Exception {
        var override = api("POST", "/oa-sync/runs", Map.of("startDate", "2026-11-22"), 202);
        String run = override.path("runId").asText();
        var reuse = api("POST", "/oa-sync/runs", Map.of("startDate", "2026-11-23"), 202);
        assertThat(reuse.path("runId").asText()).isEqualTo(run);
        assertThat(reuse.path("reused").asBoolean()).isTrue();
        assertThat(api("GET", "/oa-sync/runs/" + run, null, 200).path("startDate").asText()).isEqualTo("2026-11-22");
        Files.createFile(work.resolve("release"));
        awaitStatus(run, "SUCCEEDED");
        assertThat(requestedDates.poll(5, TimeUnit.SECONDS)).isEqualTo("2026-11-22");
        assertThat(api("GET", "/oa-sync/settings", null, 200).path("startDate").asText()).isEqualTo("2026-11-20");
        awaitStatus(start(), "SUCCEEDED");
        assertThat(requestedDates.poll(5, TimeUnit.SECONDS)).isEqualTo("2026-11-20");
        for (JsonNode invalid : List.of(JSON.nullNode(), JSON.getNodeFactory().textNode(""),
                JSON.getNodeFactory().textNode("2026-02-30"), JSON.getNodeFactory().numberNode(20261122))) {
            var data = api("POST", "/oa-sync/runs", JSON.createObjectNode().set("startDate", invalid), 422);
            assertThat(data.path("errorCode").asText()).isEqualTo("VALIDATION_FAILED");
            assertThat(data.path("fieldErrors").path("startDate").asText()).isNotBlank();
        }
        String defaults = api("POST", "/oa-sync/runs", Map.of(), 202).path("runId").asText();
        awaitStatus(defaults, "SUCCEEDED");
        assertThat(requestedDates.poll(5, TimeUnit.SECONDS)).isEqualTo("2026-11-20");
        System.out.printf("V05 override=%s fallback=%s%n", run, defaults);
    }

    @Test
    void manuallyWritesAndClearsWorkOrderFieldsAndSolutionImages() throws Exception {
        String image = uploadSolutionImage();
        var create = workOrder("初始");
        create.put("type", "REQUIREMENT").put("title", "手工扩展字段")
                .put("priorityItemId", api("GET", "/oa-sync/settings", null, 200).path("priorityItemId").asText())
                .put("problemHtml", "<p>问题正文</p>")
                .put("solutionHtml", "<p>先记录步骤</p><img src=\"/api/files/" + image + "/preview\">");
        create.putArray("solutionImageFileIds").add(image);
        var saved = api("POST", "/issues", create, 200);
        String issue = saved.path("id").asText();
        assertThat(saved.path("status").asText()).isEqualTo("UNASSIGNED");
        assertThat(saved.path("hasOaSource").asBoolean()).isFalse();
        assertWorkOrder(saved, "初始");
        assertThat(saved.path("solutionHtml").asText()).contains("先记录步骤", "/api/files/" + image + "/preview");
        assertThat(value("SELECT state FROM t_file WHERE id=" + image)).isEqualTo("BOUND");
        String path = "/issues/" + issue;
        var omitted = api("POST", path, Map.of("version", issueVersion(issue), "title", "仅改标题"), 200);
        assertWorkOrder(omitted, "初始");
        assertThat(omitted.path("solutionHtml").asText()).isEqualTo(saved.path("solutionHtml").asText());
        var update = workOrder("更新").put("version", issueVersion(issue)).put("solutionHtml", "<p><br></p>");
        update.putArray("solutionImageFileIds");
        var updated = api("POST", path, update, 200);
        assertWorkOrder(updated, "更新");
        assertThat(updated.path("solutionHtml").isNull()).isTrue();
        assertThat(updated.path("resolvedBy").isNull()).isTrue();
        assertThat(updated.path("status").asText()).isEqualTo("UNASSIGNED");
        assertThat(value("SELECT state FROM t_file WHERE id=" + image)).isEqualTo("UNBOUND");
        assertThat(api("POST", path, update, 409).path("errorCode").asText()).isNotBlank();
        var invalid = workOrder("错误").put("version", issueVersion(issue)).put("requiredCompletionDate", "2026-02-30");
        assertThat(api("POST", path, invalid, 422).path("fieldErrors").has("requiredCompletionDate")).isTrue();
        invalid.put("requiredCompletionDate", "2026-11-30").put("expectedCompletionDate", "2026-02-30");
        assertThat(api("POST", path, invalid, 422).path("fieldErrors").has("expectedCompletionDate")).isTrue();
        invalid.put("expectedCompletionDate", "2026-12-05");
        invalid.put("requiredCompletionDate", "2026-11-30").put("codeOrStructureChange", "长".repeat(121));
        assertThat(api("POST", path, invalid, 422).path("fieldErrors").has("codeOrStructureChange")).isTrue();
        var clear = JSON.createObjectNode().put("version", issueVersion(issue));
        workOrder("更新").fieldNames().forEachRemaining(clear::putNull);
        var cleared = api("POST", path, clear, 200);
        workOrder("更新").fieldNames().forEachRemaining(field -> assertThat(cleared.path(field).isNull()).isTrue());
        resolveManualIssue(issue);
    }

    @Test
    void includesInactivePeopleOnlyInRequestedOptionsAndFiltersOwners() throws Exception {
        Files.createFile(work.resolve("release"));
        var input = mappedRow("FILTER", "责任人筛选验收", "客户");
        var active = insertUser(tag + "FilterActive", "ACTIVE");
        var unset = insertUser(tag + "FilterUnset", "ACTIVE", false);
        var disabled = insertUser(tag + "FilterDisabled", "DISABLED");
        input.put("WENTCLGCS", tag + "FilterActive，" + tag + "FilterUnset");
        rows = List.of(input);
        awaitStatus(start(), "SUCCEEDED");
        String issue = sourceIssue("FILTER");
        addParticipant(issue, disabled, "OWNER");
        String options = "/users/options?q=" + tag + "Filter";
        assertThat(api("GET", options, null, 200).path("items").size()).isEqualTo(2);
        var all = api("GET", options + "&includeInactive=true", null, 200).path("items");
        assertThat(all.size()).isEqualTo(3);
        assertThat(all.toString()).contains("ACTIVE", "DISABLED").doesNotContain("passwordSet");
        for (String owner : List.of(active, unset, disabled)) {
            var matches = api("GET", "/issues?ownerId=" + owner + "&q=" + (tag + "FILTER").toUpperCase(Locale.ROOT),
                    null, 200).path("items");
            assertThat(matches.size()).isOne();
            assertThat(matches.get(0).path("id").asText()).isEqualTo(issue);
        }
    }

    @Test
    void manualCreationSkipsAnOccupiedIssueSequenceNumber() throws Exception {
        long occupied = Long.parseLong(sequence("ISSUE")) + 1;
        var number = "ISS-%06d".formatted(occupied);
        String blocker = createWithNumber(number);
        String priority = api("GET", "/oa-sync/settings", null, 200).path("priorityItemId").asText();
        var saved = api("POST", "/issues", Map.of("priorityItemId", priority, "type", "REQUIREMENT",
                "title", "手工序列冲突验收", "problemHtml", "<p>工单正文</p>"), 200);
        assertThat(saved.path("issueNo").asText()).isEqualTo("ISS-%06d".formatted(occupied + 1));
        assertThat(value("SELECT issue_no FROM t_issue WHERE id=" + blocker)).isEqualTo(number);
    }

    @Test
    void preservesNumberConflictsForRetryAndSkipsAmbiguousNames() throws Exception {
        Files.createFile(work.resolve("release"));
        var input = mappedRow("COLLIDE", "OA 编号冲突", "客户");
        var old = mappedRow("OLD", "历史编号冲突", "旧客户");
        rows = List.of(old);
        awaitStatus(start(), "SUCCEEDED");
        String oldIssue = sourceIssue("OLD");
        simulateV5(oldIssue, "OLD", "UNASSIGNED");
        insertUser(input.get("SHENQR"), "ACTIVE", false);
        insertUser(input.get("SHENQR"), "ACTIVE", false);
        input.put("CHANPXH", " — ");
        input.put("CHULIWENT02", tag + "只显示原值");
        String firstBlocker = createWithNumber(tag + "COLLIDE");
        String secondBlocker = createWithNumber(tag + "OLD");
        rows = List.of(input, old);
        String run = start();
        awaitStatus(run, "PARTIAL_FAILED");
        assertThat(value("SELECT error_code FROM t_oa_sync_failure WHERE run_id=" + run)).isEqualTo("OA_ISSUE_NO_CONFLICT");
        assertThat(value("SELECT issue_no FROM t_issue WHERE id=" + oldIssue)).isEqualTo("HIST-" + tag + "OLD");
        assertThat(value("SELECT pending_conflict FROM t_issue_oa_source WHERE issue_id=" + oldIssue)).isEqualTo("1");
        execute("UPDATE t_issue SET issue_no=CONCAT('FREE-',id) WHERE id IN (" + firstBlocker + "," + secondBlocker + ")");
        awaitStatus(start(), "SUCCEEDED");
        assertThat(value("SELECT issue_no FROM t_issue WHERE id=" + oldIssue)).isEqualTo(tag + "OLD");
        var imported = api("GET", "/issues/" + sourceIssue("COLLIDE"), null, 200);
        assertThat(imported.path("proposedBy").asText()).isEqualTo(value("SELECT id FROM t_user WHERE user_no='" + account + "'"));
        assertThat(imported.path("productId").isNull()).isTrue();
    }

    @Test
    void operationsUsesOriginalWorkOrderOnlyAndRejectsMixedUpdates() throws Exception {
        Files.createFile(work.resolve("release"));
        rows = List.of(mappedRow("OPS", "运维验证", "客户"));
        awaitStatus(start(), "SUCCEEDED");
        String id = sourceIssue("OPS");
        String manual = createWithNumber(tag + "MANUAL");
        execute("UPDATE t_issue_oa_source SET pending_customer=0,pending_product=0,pending_type=0,pending_conflict=0"
                + " WHERE issue_id=" + id);
        String basePath = "/technical-support/operations";
        String operations = basePath + "/" + id;
        String regular = "/issues/" + id;
        var page = api("GET", basePath + "?q=" + tag, null, 200);
        assertThat(page.path("total").asInt()).isOne();
        assertThat(page.path("items").get(0).path("id").asText()).isEqualTo(id);
        assertThat(api("GET", "/issues?q=" + tag, null, 200).path("total").asInt()).isEqualTo(2);
        api("GET", basePath + "/" + manual, null, 404);
        api("GET", basePath + "/" + manual + "/oa-source", null, 404);
        api("POST", basePath + "/" + manual, Map.of("version", issueVersion(manual), "title", "拒绝"), 404);
        assertThat(api("GET", operations + "/oa-source", null, 200).path("pendingReasons").size()).isZero();

        var before = api("GET", regular, null, 200);
        assertThat(page.path("items").get(0).path("hasOaSource").asBoolean()).isTrue();
        for (String path : List.of(regular, operations)) {
            String current = issueVersion(id);
            rejectWrite("POST", path, Map.of("version", current, "title", "拒绝", "type", "BUG"));
            rejectWrite("POST", path + "/transitions", Map.of("version", current, "action", "CLOSE"));
            rejectWrite("PATCH", path + "/priority", Map.of("version", current, "priorityItemId", "1"));
            rejectWrite("POST", path, Map.of("version", current, "attachmentFileIds", List.of("1")));
            rejectWrite("POST", path + "/oa-source/acknowledge", Map.of("contentHash", "a".repeat(64)));
            assertThat(api("GET", path, null, 200)).isEqualTo(before);
        }
        var archived = mappedRow("OPS", "归档后验证", "客户");
        archived.put("GUIDRQ", "2026-11-25");
        archived.put("LIUCZT", "已归档");
        rows = List.of(archived);
        awaitStatus(start(), "SUCCEEDED");
        var changed = api("GET", operations, null, 200);
        assertThat(changed.path("status").asText()).isEqualTo("CLOSED");
        assertThat(changed.path("version").asText()).isNotEqualTo(before.path("version").asText());
        assertThat(api("GET", regular, null, 200)).isEqualTo(changed);

        String version = issueVersion(id);
        var mixed = List.of(Map.of("id", id, "version", version),
                Map.of("id", manual, "version", issueVersion(manual)));
        api("POST", basePath + "/batch-status", Map.of("items", mixed, "targetStatus", "RESOLVED",
                "completionDateMode", "TODAY"), 404);
        rejectWrite("POST", "/issues/batch-status", Map.of("items", mixed, "targetStatus", "RESOLVED",
                "completionDateMode", "TODAY"));
        assertThat(issueVersion(id)).isEqualTo(version);
        assertThat(issueVersion(manual)).isEqualTo(mixed.get(1).get("version"));
        var csv = request("POST", basePath + "/exports", Map.of("filters", Map.of("q", tag, "operationsOnly", false),
                "scope", "FILTERED_ALL", "format", "CSV"));
        assertThat(csv.statusCode()).isEqualTo(200);
        assertThat(new String(csv.body(), java.nio.charset.StandardCharsets.UTF_8).toUpperCase(Locale.ROOT))
                .contains((tag + "OPS").toUpperCase(Locale.ROOT)).doesNotContain((tag + "MANUAL").toUpperCase(Locale.ROOT));
        assertThat(api("GET", "/issues?q=" + tag, null, 200).path("total").asInt()).isEqualTo(2);
    }

    @Test
    void sourceUsesIssueVisibilityAndCustomerCorrectionVersion() throws Exception {
        Files.createFile(work.resolve("release"));
        rows = List.of(mappedRow("DRAWER", "<p>原始描述</p>", "客户"));
        awaitStatus(start(), "SUCCEEDED");
        String issue = sourceIssue("DRAWER");
        String sourcePath = "/issues/" + issue + "/oa-source";
        var source = api("GET", sourcePath, null, 200);
        assertThat(source.path("rawRows").get(0).path("XIANGXMS").asText()).isEqualTo("<p>原始描述</p>");
        String version = issueVersion(issue);
        String customerPath = "/oa-sync/issues/" + issue + "/customer";
        var correction = Map.of("version", version, "customerName", tag + "补正客户");
        rejectWrite("POST", customerPath, correction);
        assertThat(issueVersion(issue)).isEqualTo(version);
        assertThat(api("GET", sourcePath, null, 200)).isEqualTo(source);
        String adminToken = token;
        try {
            token = null;
            api("GET", sourcePath, null, 401);
            token = loginReader();
            var visible = api("GET", sourcePath, null, 200);
            rejectWrite("POST", sourcePath + "/acknowledge", Map.of("contentHash", visible.path("contentHash").asText()));
            api("POST", customerPath, correction, 403);
        } finally {
            token = adminToken;
        }
    }

    @Test
    void queuedCancelCrashRecoveryAndRunningCancel() throws Exception {
        rows = List.of(row("A","甲","甲"), row("B","乙","乙"), row("C","丙","丙"));
        String queued = start();
        assertThat(start()).isEqualTo(queued);
        cancel(queued);
        cancel(queued);
        awaitStatus(queued, "FAILED");
        assertCounts(queued, 0, 0, 0, 0);
        String interrupted = start();
        assertThat(interrupted).isNotEqualTo(queued);
        installBlock("B");
        Files.createFile(work.resolve("release"));
        waitFor("second item entered its transaction", () -> enteredGate() && committed(interrupted) == 1);
        killApp();
        removeTrigger();
        startApp(false);
        var old = awaitStatus(interrupted, "FAILED");
        assertThat(old.path("batchError").asText()).isNotBlank();
        assertCounts(interrupted, 1, 0, 0, 0);
        String replay = start();
        awaitStatus(replay, "SUCCEEDED");
        assertCounts(replay, 2, 0, 1, 0);

        rows = List.of(row("D","丁","丁"),row("E","戊","戊"),row("F","己","己"));
        // Block the second source insert after one commit, then cancel the real worker.
        installBlock("E");
        String stopped = start();
        waitFor("first durable item before stop", () -> enteredGate() && committed(stopped) == 1);
        cancel(stopped);
        value("SELECT RELEASE_LOCK('" + tag + "')");
        var result = awaitStatus(stopped, "FAILED");
        int done = committed(stopped);
        assertThat(done).isBetween(1, 2);
        assertThat(result.path("failureExportable").asBoolean()).isTrue();
        var download = request("GET", "/oa-sync/runs/" + stopped + "/failures.xlsx", null);
        assertThat(download.statusCode()).isEqualTo(200);
        assertThat(download.headers().firstValue("Cache-Control")).contains("no-store");
        try (var workbook = new org.apache.poi.xssf.usermodel.XSSFWorkbook(new java.io.ByteArrayInputStream(download.body()))) {
            var sheet = workbook.getSheetAt(0);
            assertThat(sheet.getLastRowNum()).isEqualTo(1);
            assertThat(sheet.getRow(1).getCell(0).getStringCellValue()).isEqualTo(stopped);
            assertThat(sheet.getRow(1).getCell(6).getStringCellValue()).contains("停");
        }
        assertThat(value("SELECT COUNT(DISTINCT action) FROM t_operation_log WHERE target_type='OA_SYNC_RUN' AND target_id=" + stopped
                + " AND actor_id=(SELECT id FROM t_user WHERE user_no='" + account + "')")).isEqualTo("3");
        assertThat(value("SELECT COUNT(*) FROM t_operation_log WHERE target_type='OA_SYNC_RUN' AND target_id=" + stopped
                + " AND action='FAILURE_EXPORT_REQUESTED' AND change_summary->>'$.format'='XLSX'")).isEqualTo("1");
        System.out.printf("V03 queued=%s crash=%s replay=%s stopped=%s committed=%d%n", queued, interrupted, replay, stopped, done);
    }

    @Test
    void rejectsHistoricalCloseAndPreservesPreviouslyClosedOaFields() throws Exception {
        Files.createFile(work.resolve("release"));
        var first = mappedRow("HIST", "原 OA 内容", "历史关闭客户");
        first.put("SHENQRQ", "2025-08-20");
        first.put("YUJWCRQ", "2025-09-02");
        rows = List.of(first);
        awaitStatus(start(), "SUCCEEDED");
        String id = sourceIssue("HIST");

        String endpoint = "/issues/historical-status";
        var selected = Map.of("id", id, "version", issueVersion(id));
        var invalid = Map.of("cutoffDate", "2025-08-19", "scope", "SELECTED", "items", List.of(selected));
        rejectWrite("POST", endpoint, invalid);
        var candidates = api("GET", endpoint + "/candidates?cutoffDate=2025-08-20&pageSize=100", null, 200);
        assertThat(candidates.path("page").path("items").toString()).doesNotContain(tag + "HIST");
        var detail = readHistoricalState(id, "IN_PROGRESS", null);
        assertThat(detail.path("description").isNull()).isTrue();
        assertThat(detail.path("transitions")).isEmpty();

        var valid = Map.of("cutoffDate", "2025-08-20", "scope", "SELECTED", "items", List.of(selected));
        rejectWrite("POST", endpoint, valid);
        api("POST", endpoint, Map.of("cutoffDate", "2025-08-20", "scope", "ALL_MATCHING"), 200);
        assertThat(issueVersion(id)).isEqualTo(selected.get("version"));
        assertThat(value("SELECT COUNT(*) FROM t_operation_log WHERE action='HISTORICAL_STATUS' AND target_id=" + id))
                .isEqualTo("0");
        String manualDate = "2025-09-02";
        String description = "历史版本中已关闭";
        execute("UPDATE t_issue SET status='CLOSED',actual_completion_date='" + manualDate
                + "',closed_on='2025-09-03',description='" + description + "',version=version+1 WHERE id=" + id);
        legacyFlag(id, "historicalClosed");
        assertThat(archivalFlag(id)).isEqualTo("true");

        var invalidArchive = new HashMap<>(first);
        invalidArchive.put("XIANGXMS", "变更后的 OA 内容");
        invalidArchive.put("LIUCZT", "未归档");
        invalidArchive.put("GUIDRQ", "2025-02-30");
        invalidArchive.put("SHIJWCRQ", "2025-09-23");
        rows = List.of(invalidArchive);
        awaitStatus(start(), "SUCCEEDED");
        var stillClosed = readHistoricalState(id, "CLOSED", manualDate);
        assertThat(stillClosed.path("description").asText()).isEqualTo(description);
        assertThat(stillClosed.path("resolvedOn").isNull()).isTrue();
        assertThat(archivalFlag(id)).isEqualTo("true");
        assertThat(value("SELECT pending_conflict FROM t_issue_oa_source WHERE issue_id=" + id)).isEqualTo("1");

        preserveHistoryWhenOrdinaryUserAttemptsReopen(id);
        reopenAndSyncIssue(first, id);
    }

    private void preserveHistoryWhenOrdinaryUserAttemptsReopen(String id) throws Exception {
        var department = value("SELECT id FROM t_department WHERE dept_no='ROOT'");
        var user = api("POST", "/users", Map.of("displayName", "历史更新普通验收" + tag, "departmentId", department,
                "initialPassword", password), 200);
        String adminToken = token;
        try {
            token = api("POST", "/auth/login", Map.of("userNo", user.path("userNo").asText(), "password", password), 200)
                    .path("accessToken").asText();
            api("GET", "/issues/historical-status/candidates", null, 403);
            api("POST", "/issues/historical-status", Map.of("cutoffDate", "2025-08-20", "scope", "ALL_MATCHING"), 403);
            rejectIssueEdit(id, Map.of("version", issueVersion(id), "status", "IN_PROGRESS"));
            assertThat(archivalFlag(id)).isEqualTo("true");
        } finally {
            token = adminToken;
        }
        rejectIssueEdit(id, Map.of("version", issueVersion(id), "status", "CLOSED", "actualCompletionDate", "2025-09-02"));
    }

    private void reopenAndSyncIssue(Map<String, String> first, String id) throws Exception {
        rejectIssueEdit(id, Map.of("version", issueVersion(id), "status", "IN_PROGRESS"));
        assertThat(archivalFlag(id)).isEqualTo("true");
        // Counterexample from a snapshot reopened before migration.
        seedPreviousReopen(id);
        var pending = new HashMap<>(first);
        pending.put("XIANGXMS", "重开后 OA 内容");
        pending.put("SHIJWCRQ", "2025-09-23");
        rows = List.of(pending);
        awaitStatus(start(), "SUCCEEDED");
        var resolved = readHistoricalState(id, "RESOLVED", "2025-09-23");
        assertThat(resolved.path("resolvedOn").asText()).isEqualTo("2025-09-23");
    }

    private JsonNode readHistoricalState(String id, String status, String date) throws Exception {
        var detail = api("GET", "/issues/" + id, null, 200);
        assertThat(detail.path("status").asText()).isEqualTo(status);
        assertThat(detail.path("actualCompletionDate").asText(null)).isEqualTo(date);
        return detail;
    }

    private String archivalFlag(String id) throws Exception {
        return value("SELECT JSON_EXTRACT(mapping_values,'$.historicalClosed') FROM t_issue_oa_source WHERE issue_id=" + id);
    }

    @Test
    void previewsAndClosesIssuesWithAllFourArchiveDatePriorities() throws Exception {
        String cutoff = "2025-06-20";
        var sourceDates = List.of(
                List.of("2025-06-25", "2025-06-26", "2025-06-27"),
                List.of("NULL", "2025-06-26", "2025-06-27"),
                List.of("NULL", "NULL", "2025-06-27"),
                List.of("NULL", "NULL", "NULL"));
        var expected = List.of("2025-06-25", "2025-06-26", "2025-06-27", cutoff);
        var numbers = new java.util.ArrayList<String>();
        var selected = new java.util.ArrayList<Map<String, String>>();
        for (int index = 0; index < sourceDates.size(); index++) {
            String number = tag + "PRIORITY" + index;
            numbers.add(number);
            selected.add(seedHistoricalIssue(number, cutoff, sourceDates.get(index)));
        }
        var candidates = api("GET", "/issues/historical-status/candidates?cutoffDate=" + cutoff + "&pageSize=100",
                null, 200).path("page").path("items");
        for (int index = 0; index < numbers.size(); index++) {
            assertHistoricalCandidate(candidates, numbers.get(index), expected.get(index));
        }
        var result = api("POST", "/issues/historical-status",
                Map.of("cutoffDate", cutoff, "scope", "SELECTED", "items", selected), 200);
        assertThat(result.path("updatedCount").asInt()).isEqualTo(4);
        assertThat(result.path("skippedCount").asInt()).isZero();
        for (int index = 0; index < selected.size(); index++) {
            var detail = api("GET", "/issues/" + selected.get(index).get("id"), null, 200);
            assertThat(detail.path("actualCompletionDate").asText()).isEqualTo(expected.get(index));
            assertThat(detail.path("status").asText()).isEqualTo("CLOSED");
            assertThat(detail.path("description").asText()).startsWith("已有说明\n强制历史状态更新");
        }
    }

    private Map<String, String> seedHistoricalIssue(String number, String cutoff, List<String> dates) throws Exception {
        try (var insert = db.prepareStatement("""
                INSERT INTO t_issue(issue_no,title,type,status,proposed_by,proposed_on,problem_html,description,
                    actual_completion_date,expected_completion_date,required_completion_date,create_time,update_time)
                SELECT ?, '优先级验收', 'BUG', 'RESOLVED', id, ?, '<p>验收工单</p>', '已有说明', ?, ?, ?,
                    UTC_TIMESTAMP(3), UTC_TIMESTAMP(3) FROM t_user WHERE user_no=?
                """)) {
            insert.setString(1, number);
            insert.setString(2, cutoff);
            for (int i = 0; i < dates.size(); i++) {
                String date = dates.get(i);
                insert.setDate(i + 3, "NULL".equals(date) ? null : java.sql.Date.valueOf(date));
            }
            insert.setString(6, account);
            assertThat(insert.executeUpdate()).isOne();
        }
        return Map.of("id", value("SELECT id FROM t_issue WHERE issue_no='" + number + "'"), "version", "0");
    }

    private static void assertHistoricalCandidate(JsonNode candidates, String number, String target) {
        var match = java.util.stream.StreamSupport.stream(candidates.spliterator(), false)
                .filter(item -> number.equals(item.path("issueNo").asText())).findFirst();
        assertThat(match).hasValueSatisfying(row -> assertThat(row.path("targetActualCompletionDate").asText()).isEqualTo(target));
    }

    @Test
    void previewsAndUpdatesClosedIssuesWithBothDateFallbackOrders() throws Exception {
        String cutoff = "1900-06-20";
        var samples = historicalDateSamples(cutoff);
        var ids = new ArrayList<String>();
        for (int i = 0; i < samples.size(); i++) {
            var sample = samples.get(i);
            ids.add(seedDateIssue("DATE" + i, "CLOSED", cutoff, sample.actual(), sample.expected(),
                    sample.required(), sample.archived()));
        }
        seedDateIssue("OPEN", "IN_PROGRESS", cutoff, null, null, null, null);
        seedDateIssue("LATE", "CLOSED", "1900-06-21", null, null, null, null);
        seedDateIssue("FILLED", "CLOSED", cutoff, cutoff, cutoff, null, null);

        var first = historicalDatePage(cutoff, 1);
        var second = historicalDatePage(cutoff, 2);
        assertThat(first.path("total").intValue()).isEqualTo(samples.size());
        assertThat(first.path("items")).hasSize(10);
        assertThat(second.path("items")).hasSize(1);
        var rows = new HashMap<String, JsonNode>();
        List.of(first, second).forEach(page -> page.path("items").forEach(row -> rows.put(row.path("id").asText(), row)));
        assertThat(rows.keySet()).containsExactlyInAnyOrderElementsOf(ids);
        for (int i = 0; i < samples.size(); i++) assertDateCandidate(rows.get(ids.get(i)), samples.get(i));

        var selection = new ArrayList<Map<String, String>>();
        first.path("items").forEach(row -> selection.add(Map.of("id", row.path("id").asText(),
                "version", row.path("version").asText())));
        var selected = api("POST", HISTORICAL_DATES, Map.of("cutoffDate", cutoff, "scope", "SELECTED",
                "items", selection.subList(0, 2)), 200);
        assertDateUpdateCounts(selected, 2);
        assertThat(historicalDatePage(cutoff, 1).path("total").intValue()).isEqualTo(9);
        var all = api("POST", HISTORICAL_DATES, Map.of("cutoffDate", cutoff, "scope", "ALL_MATCHING"), 200);
        assertDateUpdateCounts(all, 9);
        assertThat(historicalDatePage(cutoff, 1).path("total").intValue()).isZero();
        for (int i = 0; i < samples.size(); i++) assertDateUpdate(ids.get(i), samples.get(i));
        assertHistoricalDateAdminOnly(cutoff);
    }

    private JsonNode historicalDatePage(String cutoff, int page) throws Exception {
        var response = api("GET", HISTORICAL_DATES + "/candidates?cutoffDate=" + cutoff + "&pageNum=" + page,
                null, 200);
        assertThat(response.path("cutoffDate").asText()).isEqualTo(cutoff);
        assertThat(response.path("defaultCutoffDate").asText())
                .isEqualTo(LocalDate.now(ZoneId.of("Asia/Shanghai")).minusYears(1).toString());
        return response.path("page");
    }

    private List<DateSample> historicalDateSamples(String cutoff) {
        String actual = "1900-06-23", expected = "1900-06-24", required = "1900-06-25", archived = "1900-06-26";
        return List.of(
                new DateSample(null, expected, required, archived, expected, expected, "预计完成日期", null),
                new DateSample(null, null, required, archived, required, required, "要求完成日期", "要求完成日期"),
                new DateSample(null, null, null, archived, archived, archived, "归档日期", "归档日期"),
                new DateSample(null, null, null, null, cutoff, cutoff, "申请日期", "申请日期"),
                new DateSample(actual, null, required, archived, actual, actual, null, "实际完成日期"),
                new DateSample(null, null, required, null, required, required, "要求完成日期", "要求完成日期"),
                new DateSample(null, null, null, archived, archived, archived, "归档日期", "归档日期"),
                new DateSample(null, expected, null, null, expected, expected, "预计完成日期", null),
                new DateSample(actual, null, null, null, actual, actual, null, "实际完成日期"),
                new DateSample(null, null, null, null, cutoff, cutoff, "申请日期", "申请日期"),
                new DateSample(null, null, required, archived, required, required, "要求完成日期", "要求完成日期"));
    }

    private String seedDateIssue(String suffix, String status, String proposed, String actual, String expected,
                                 String required, String archive) throws Exception {
        try (var insert = db.prepareStatement("""
                INSERT INTO t_issue(issue_no,title,type,status,proposed_by,proposed_on,problem_html,description,
                    actual_completion_date,expected_completion_date,required_completion_date,closed_on,create_time,update_time)
                SELECT ?, '历史日期验收', 'BUG', ?, id, ?, '<p>验收工单</p>', '已有说明', ?, ?, ?, ?,
                    UTC_TIMESTAMP(3), UTC_TIMESTAMP(3) FROM t_user WHERE user_no=?
                """)) {
            insert.setString(1, tag + suffix);
            insert.setString(2, status);
            insert.setString(3, proposed);
            insert.setString(4, actual);
            insert.setString(5, expected);
            insert.setString(6, required);
            insert.setString(7, archive);
            insert.setString(8, account);
            assertThat(insert.executeUpdate()).isOne();
        }
        return value("SELECT id FROM t_issue WHERE issue_no='" + tag + suffix + "'");
    }

    private static void assertDateCandidate(JsonNode row, DateSample sample) {
        assertThat(row.path("status").asText()).isEqualTo("CLOSED");
        assertThat(row.path("actualCompletionDate").asText(null)).isEqualTo(sample.actual());
        assertThat(row.path("expectedCompletionDate").asText(null)).isEqualTo(sample.expected());
        assertThat(row.path("targetActualCompletionDate").asText()).isEqualTo(sample.targetActual());
        assertThat(row.path("targetExpectedCompletionDate").asText()).isEqualTo(sample.targetExpected());
        assertThat(row.path("actualDateSource").asText(null)).isEqualTo(sample.actualSource());
        assertThat(row.path("expectedDateSource").asText(null)).isEqualTo(sample.expectedSource());
    }

    private void assertDateUpdate(String id, DateSample sample) throws Exception {
        var detail = readHistoricalState(id, "CLOSED", sample.targetActual());
        assertThat(detail.path("expectedCompletionDate").asText()).isEqualTo(sample.targetExpected());
        assertThat(detail.path("description").asText()).startsWith("已有说明\n历史日期更新：");
        assertThat(detail.path("transitions")).isEmpty();
    }

    private static void assertDateUpdateCounts(JsonNode result, int updated) {
        assertThat(result.path("updatedCount").intValue()).isEqualTo(updated);
        assertThat(result.path("skippedCount").intValue()).isZero();
    }

    private void assertHistoricalDateAdminOnly(String cutoff) throws Exception {
        String adminToken = token;
        try {
            token = loginReader();
            api("GET", HISTORICAL_DATES + "/candidates?cutoffDate=" + cutoff, null, 403);
            api("POST", HISTORICAL_DATES, Map.of("cutoffDate", cutoff, "scope", "ALL_MATCHING"), 403);
        } finally {
            token = adminToken;
        }
    }

    @Test
    void rejectsOaDateBackfillAndRetainsFlagsFromOldVersions() throws Exception {
        Files.createFile(work.resolve("release"));
        String archiveDate = "2025-09-03";
        String cutoff = "2025-08-20";
        var original = dateRow("FILLOA", Map.of("GUIDRQ", archiveDate, "SHENQRQ", cutoff,
                "WENTCLGCS", tag + "日期保护工程师"));
        rows = List.of(original);
        awaitStatus(start(), "SUCCEEDED");
        String issue = sourceIssue("FILLOA");
        var imported = readHistoricalState(issue, "CLOSED", null);
        assertThat(imported.path("expectedCompletionDate").isNull()).isTrue();
        String prior = "人工说明\n" + imported.path("description").asText();
        setManualDescription(issue, prior);
        var selection = Map.of("id", issue, "version", issueVersion(issue));
        rejectWrite("POST", HISTORICAL_DATES, Map.of("cutoffDate", cutoff, "scope", "SELECTED", "items", List.of(selection)));
        assertThat(issueVersion(issue)).isEqualTo(selection.get("version"));
        assertThat(datesFilledFlag(issue)).isNull();
        assertThat(historicalDatePage(cutoff, 1).path("items").toString()).doesNotContain(tag + "FILLOA");

        String manual = seedDateIssue("NONOA", "CLOSED", cutoff, null, null, null, archiveDate);
        setManualDescription(manual, prior);
        var result = api("POST", HISTORICAL_DATES, Map.of("cutoffDate", cutoff, "scope", "SELECTED",
                "items", List.of(Map.of("id", manual, "version", issueVersion(manual)))), 200);
        assertDateUpdateCounts(result, 1);
        assertDateBackfillAudit(manual, cutoff, archiveDate);
        execute("UPDATE t_issue SET actual_completion_date='" + archiveDate + "',expected_completion_date='" + archiveDate
                + "',version=version+1 WHERE id=" + issue);
        legacyFlag(issue, "historicalDatesFilled");
        setManualDescription(issue, readHistoricalState(manual, "CLOSED", archiveDate).path("description").asText());
        String note = assertBackfilledOaDates(issue, archiveDate, prior);

        var changed = new HashMap<>(original);
        changed.put("XIANGXMS", "日期已补齐后的 OA 内容变更");
        rows = List.of(changed);
        String refresh = start();
        awaitStatus(refresh, "SUCCEEDED");
        assertCounts(refresh, 0, 1, 0, 0);
        assertThat(assertBackfilledOaDates(issue, archiveDate, prior)).isEqualTo(note);
        reopenBackfilledIssue(issue, changed);
    }

    private String assertBackfilledOaDates(String id, String date, String prior) throws Exception {
        var detail = readHistoricalState(id, "CLOSED", date);
        assertThat(detail.path("expectedCompletionDate").asText()).isEqualTo(date);
        assertThat(detail.path("transitions")).isEmpty();
        String description = detail.path("description").asText();
        String line = "历史日期更新：实际完成日期更新为" + date + "（取自归档日期），预计完成日期更新为"
                + date + "（取自归档日期），更新日期";
        assertThat(description).startsWith(prior + "\n" + line).endsWith("，更新人：OA 验收");
        assertThat(archivalFlag(id)).isNull();
        assertThat(datesFilledFlag(id)).isEqualTo("true");
        return description;
    }

    private void assertDateBackfillAudit(String id, String cutoff, String date) throws Exception {
        String actor = value("SELECT id FROM t_user WHERE user_no='" + account + "'");
        var audits = api("GET", "/system/security-audit?targetType=ISSUE&action=HISTORICAL_DATE&actorId=" + actor,
                null, 200);
        assertThat(audits.path("items")).hasSize(1);
        var audit = audits.path("items").get(0);
        assertThat(audit.path("action").asText()).isEqualTo("HISTORICAL_DATE");
        assertThat(audit.path("targetId").textValue()).isEqualTo(id);
        var summary = audit.path("metadata");
        assertThat(summary.path("cutoffDate").asText()).isEqualTo(cutoff);
        for (String field : List.of("actual", "expected")) {
            assertThat(summary.path(field + "CompletionDateBefore").asText()).isEqualTo("—");
            assertThat(summary.path(field + "CompletionDateAfter").asText()).isEqualTo(date);
            assertThat(summary.path(field + "DateSource").asText()).isEqualTo("归档日期");
        }
    }

    private void reopenBackfilledIssue(String id, Map<String, String> changed) throws Exception {
        var update = JSON.createObjectNode().put("version", issueVersion(id)).put("status", "IN_PROGRESS")
                .putNull("actualCompletionDate");
        rejectIssueEdit(id, update);
        assertThat(datesFilledFlag(id)).isEqualTo("true");
        seedPreviousReopen(id);
        readHistoricalState(id, "IN_PROGRESS", null);
        assertThat(datesFilledFlag(id)).isNull();
        assertThat(archivalFlag(id)).isNull();

        changed.put("XIANGXMS", "重开后的 OA 内容变更");
        changed.put("LIUCZT", "未归档");
        changed.put("SHIJWCRQ", "2025-09-20");
        changed.remove("GUIDRQ");
        rows = List.of(changed);
        awaitStatus(start(), "SUCCEEDED");
        readHistoricalState(id, "RESOLVED", "2025-09-20");
        assertThat(datesFilledFlag(id)).isNull();
    }

    private void seedPreviousReopen(String id) throws Exception {
        execute("UPDATE t_issue SET status='IN_PROGRESS',actual_completion_date=NULL,closed_by=NULL,closed_on=NULL,"
                + "version=version+1 WHERE id=" + id);
        execute("UPDATE t_issue_oa_source SET mapping_values=JSON_REMOVE(mapping_values,'$.historicalClosed',"
                + "'$.historicalDatesFilled') WHERE issue_id=" + id);
        assertThat(archivalFlag(id)).isNull();
    }

    private String datesFilledFlag(String id) throws Exception {
        return value("SELECT JSON_EXTRACT(mapping_values,'$.historicalDatesFilled') FROM t_issue_oa_source WHERE issue_id=" + id);
    }

    private record DateSample(String actual, String expected, String required, String archived,
                              String targetActual, String targetExpected, String actualSource, String expectedSource) { }

    private boolean enteredGate() throws Exception {
        return value("SELECT IS_USED_LOCK('" + tag + "entered')") != null;
    }

    private void installBlock(String suffix) throws Exception {
        installBlock("INSERT", suffix);
    }

    private void installBlock(String event, String suffix) throws Exception {
        assertThat(value("SELECT GET_LOCK('" + tag + "',0)")).isEqualTo("1");
        installTrigger(event, "IF NEW.danh='" + tag + suffix + "' THEN DO GET_LOCK('" + tag + "entered',0); "
                + "DO GET_LOCK('" + tag + "',45); DO RELEASE_LOCK('" + tag + "'); "
                + "DO RELEASE_LOCK('" + tag + "entered'); END IF;");
    }

    private void installTrigger(String condition) throws Exception {
        installTrigger("INSERT", condition);
    }

    private void installTrigger(String event, String condition) throws Exception {
        trigger = "oa_it_" + tag;
        try (var sql = db.createStatement()) {
            sql.execute("CREATE TRIGGER " + trigger + " BEFORE " + event
                    + " ON t_issue_oa_source FOR EACH ROW BEGIN " + condition + " END");
        }
    }

    private void removeTrigger() throws Exception {
        if (trigger == null) return;
        try (var sql = db.createStatement()) {
            value("SELECT RELEASE_LOCK('" + tag + "')");
            sql.execute("DROP TRIGGER IF EXISTS " + trigger);
            trigger = null;
        }
    }

    private String endpoint() {
        return "http://127.0.0.1:" + fixture.getAddress().getPort() + "/TuShu/getWorkflowInfo";
    }

    private Map<String,String> row(String suffix, String description, String customer) {
        return Map.of("DANH", tag + suffix, "XIANGXMS", description, "KEHMC", tag + customer, "RENWULX", "问题");
    }

    private Map<String, String> mappedRow(String suffix, String description, String customer) {
        var values = new HashMap<>(row(suffix, description, customer));
        values.put("SHENQR", tag + "申请人" + suffix);
        values.put("SHENQRQ", " 2026/11/18 09:30:00 ");
        values.put("CHANPXH", tag + "型号" + suffix);
        values.put("WENTCLGCS", tag + "工程师甲" + suffix + "， " + tag + "工程师乙" + suffix + ";" + tag + "工程师甲" + suffix);
        values.put("CHULIWENT03", "<p style=\"font-family: Arial\">处理完毕</p>");
        values.put("DINGZHIDJLX", "协议对接");
        values.put("XIUGDM", "修改代码");
        values.put("YUNWCL", "可以");
        values.put("YUJJCRQ", "2026-11-30T10:00:00");
        return values;
    }

    private Map<String, String> expectedRow(String suffix, boolean engineer) {
        var input = mappedRow(suffix, "预计完成日期验收", "预计日期客户" + suffix);
        input.put("YUJWCRQ", OA_EXPECTED);
        if (!engineer) input.remove("WENTCLGCS");
        return input;
    }

    private void editLifecycle(String suffix, String status) throws Exception {
        String id = sourceIssue(suffix);
        rejectIssueEdit(id, Map.of("version", issueVersion(id), "status", status, "actualCompletionDate", "2026-11-27"));
        String actor = value("SELECT id FROM t_user WHERE user_no='" + account + "'");
        String attribution = switch (status) {
            case "CLOSED" -> ",closed_by=" + actor + ",closed_on='2026-11-27'";
            case "RESOLVED" -> ",resolved_by=" + actor + ",resolved_on='2026-11-27',resolved_at=UTC_TIMESTAMP(3)";
            default -> "";
        };
        execute("UPDATE t_issue SET status='" + status + "',actual_completion_date='2026-11-27',version=version+1"
                + attribution + " WHERE id=" + id);
        if ("UNASSIGNED".equals(status)) {
            execute("DELETE FROM t_issue_participant WHERE role='OWNER' AND issue_id=" + id);
            legacyFlag(id, "ownersConfirmed");
        }
    }

    private String lifecycleState(String issue) throws Exception {
        return value("SELECT CAST(JSON_ARRAY(status,actual_completion_date,resolved_by,resolved_on,closed_by,closed_on,description)"
                + " AS CHAR) FROM t_issue WHERE id=" + issue);
    }

    private void setManualDescription(String issue, String description) throws Exception {
        try (var update = db.prepareStatement("UPDATE t_issue SET description=? WHERE id=?")) {
            update.setString(1, description);
            update.setLong(2, Long.parseLong(issue));
            assertThat(update.executeUpdate()).isOne();
        }
    }

    private void downgradeExpected(String suffix, int mappingVersion, String baseline, String current) throws Exception {
        String issue = sourceIssue(suffix);
        try (var update = db.prepareStatement("UPDATE t_issue SET expected_completion_date=? WHERE id=?")) {
            update.setString(1, current);
            update.setLong(2, Long.parseLong(issue));
            update.executeUpdate();
        }
        try (var update = db.prepareStatement("""
                UPDATE t_issue_oa_source SET mapping_version=?,synced_at=?,
                    mapping_values=JSON_SET(mapping_values, '$.fields.expectedCompletionDate', CAST(? AS CHAR))
                WHERE issue_id=?
                """)) {
            update.setInt(1, mappingVersion);
            update.setString(2, OLD_SYNC_TIME);
            update.setString(3, baseline);
            update.setLong(4, Long.parseLong(issue));
            assertThat(update.executeUpdate()).isOne();
        }
    }

    private String startBlockedReplay(String firstLagging, int expectedTotal) throws Exception {
        installBlock("UPDATE", firstLagging);
        try {
            String replay = start();
            waitFor("replay stage opened", this::enteredGate);
            var running = api("GET", "/oa-sync/runs/" + replay, null, 200);
            assertThat(running.path("stage").asText()).isEqualTo("REPLAYING");
            assertThat(running.path("rawRowCount").asInt()).isOne();
            assertThat(running.path("totalCount").asInt()).isEqualTo(expectedTotal);
            assertThat(running.path("processedCount").asInt()).isOne();
            return replay;
        } finally {
            value("SELECT RELEASE_LOCK('" + tag + "')");
        }
    }

    private void assertExpectedDate(String suffix, String expected) throws Exception {
        String issue = sourceIssue(suffix);
        assertThat(value("SELECT expected_completion_date FROM t_issue WHERE id=" + issue)).isEqualTo(expected);
    }

    private void assertReplayedExpected(String suffix, String expected, String baseline, String conflict) throws Exception {
        String issue = sourceIssue(suffix);
        assertExpectedDate(suffix, expected);
        assertPendingConflict(issue, conflict);
        assertThat(value("SELECT mapping_version FROM t_issue_oa_source WHERE issue_id=" + issue)).isEqualTo("6");
        assertThat(value("SELECT synced_at FROM t_issue_oa_source WHERE issue_id=" + issue)).isEqualTo(OLD_SYNC_TIME);
        String expression = baseline == null ? "JSON_TYPE(JSON_EXTRACT(mapping_values, '$.fields.expectedCompletionDate'))"
                : "mapping_values->>'$.fields.expectedCompletionDate'";
        assertThat(value("SELECT " + expression + " FROM t_issue_oa_source WHERE issue_id=" + issue))
                .isEqualTo(baseline == null ? "NULL" : baseline);
    }

    private void assertArchiveCounts(String suffix, String count) throws Exception {
        String project = tag + "客户 " + suffix;
        String product = tag + "型号" + suffix;
        String requester = tag + "申请人" + suffix;
        assertThat(value("SELECT COUNT(*) FROM t_user WHERE display_name='" + requester
                + "' AND status='ACTIVE' AND password_hash IS NOT NULL AND is_system_admin=0"
                + " AND REGEXP_LIKE(user_no,'^[a-z0-9]+$','c')"))
                .isEqualTo(count);
        assertThat(value("SELECT COUNT(*) FROM t_user WHERE display_name IN ('" + tag + "工程师甲" + suffix + "','"
                + tag + "工程师乙" + suffix + "') AND password_hash IS NOT NULL"
                + " AND REGEXP_LIKE(user_no,'^[a-z0-9]+$','c')"))
                .isEqualTo(count.equals("1") ? "2" : "0");
        assertThat(value("SELECT COUNT(*) FROM t_integration_project WHERE name='" + project
                + "' AND REGEXP_LIKE(project_no,'^OA-P-[0-9]{5}$','c')")).isEqualTo(count);
        assertThat(value("SELECT COUNT(*) FROM t_product WHERE name='" + product
                + "' AND REGEXP_LIKE(product_no,'^OA-H-[0-9]{5}$','c')")).isEqualTo(count);
    }

    private void assertImportedWorkOrder(String suffix) throws Exception {
        var detail = api("GET", "/issues/" + sourceIssue(suffix), null, 200);
        assertThat(detail.path("issueNo").asText()).isEqualTo(tag + suffix);
        assertThat(detail.path("proposerName").asText()).isEqualTo(tag + "申请人" + suffix);
        assertThat(detail.path("proposedOn").asText()).isEqualTo("2026-11-18");
        assertThat(detail.path("requiredCompletionDate").asText()).isEqualTo("2026-11-30");
        assertThat(detail.path("expectedCompletionDate").asText()).isEqualTo("2026-11-30");
        assertThat(detail.path("status").asText()).isEqualTo("IN_PROGRESS");
        assertThat(detail.path("actualCompletionDate").isNull()).isTrue();
        assertThat(detail.path("transitions").isEmpty()).isTrue();
        assertThat(detail.path("solutionHtml").asText()).contains("处理完毕").doesNotContain("style");
        assertThat(detail.path("participants").size()).isEqualTo(2);
    }

    private String sourceIssue(String suffix) throws Exception {
        return value("SELECT issue_id FROM t_issue_oa_source WHERE danh='" + tag + suffix + "'");
    }

    private String issueVersion(String issue) throws Exception {
        return value("SELECT version FROM t_issue WHERE id=" + issue);
    }

    private JsonNode assertLifecycle(String suffix, String status, String date) throws Exception {
        String issue = sourceIssue(suffix);
        var detail = api("GET", "/issues/" + issue, null, 200);
        assertThat(detail.path("status").asText()).isEqualTo(status);
        assertThat(detail.path("actualCompletionDate").asText(null)).isEqualTo(date);
        assertThat(detail.path("transitions").isEmpty()).isTrue();
        assertThat(value("SELECT mapping_version FROM t_issue_oa_source WHERE issue_id=" + issue)).isEqualTo("6");
        return detail;
    }

    private void assertCloseNote(String suffix, JsonNode detail, String manual, String system) throws Exception {
        String expectedDescription = manual == null ? system : system == null ? manual : manual + "\n" + system;
        assertThat(detail.path("description").asText(null)).isEqualTo(expectedDescription);
        assertThat(value("SELECT NULLIF(mapping_values->>'$.closeNote','null') FROM t_issue_oa_source WHERE issue_id="
                + sourceIssue(suffix))).isEqualTo(system);
    }

    private void assertPendingConflict(String issue, String expected) throws Exception {
        assertThat(value("SELECT pending_conflict FROM t_issue_oa_source WHERE issue_id=" + issue)).isEqualTo(expected);
    }

    private void setV3ExpectedDateBaseline(String issue) throws Exception {
        execute("UPDATE t_issue SET expected_completion_date=required_completion_date WHERE id=" + issue);
        execute("""
                UPDATE t_issue_oa_source SET mapping_version=3,
                    mapping_values=JSON_SET(mapping_values, '$.fields.expectedCompletionDate', '2026-11-30')
                WHERE issue_id=
                """ + issue);
    }

    private String oaAuditCount(String run, String action) throws Exception {
        return value("SELECT COUNT(*) FROM t_operation_log WHERE target_type='ISSUE' AND action='" + action
                + "' AND change_summary->>'$.runId'='" + run + "'");
    }

    private JsonNode assertLifecycleAudit(String issue, String run, String before, String after,
                                      String dateBefore, String dateAfter) throws Exception {
        String audit = value("SELECT change_summary FROM t_operation_log WHERE target_type='ISSUE' AND target_id="
                + issue + " AND change_summary->>'$.runId'='" + run + "'");
        var summary = JSON.readTree(audit);
        assertThat(summary.path("runId").asText()).isEqualTo(run);
        assertThat(summary.path("statusBefore").asText(null)).isEqualTo(before);
        assertThat(summary.path("statusAfter").asText()).isEqualTo(after);
        assertThat(summary.path("actualCompletionDateBefore").asText(null)).isEqualTo(dateBefore);
        assertThat(summary.path("actualCompletionDateAfter").asText(null)).isEqualTo(dateAfter);
        return summary;
    }

    private void simulateV5(String issue, String suffix, String status) throws Exception {
        execute("UPDATE t_issue_oa_source SET mapping_version=1,mapping_values=NULL WHERE issue_id=" + issue);
        execute("""
                UPDATE t_issue SET issue_no='HIST-%s',proposed_on=CURRENT_DATE,
                    proposed_by=(SELECT id FROM t_user WHERE user_no='%s'),custom_integration_type=NULL,
                    oa_task_type=NULL,code_or_structure_change=NULL,operations_self_handling=NULL,
                    required_completion_date=NULL,expected_completion_date=NULL,solution_html=NULL,status='%s'
                 WHERE id=%s
                """.formatted(tag + suffix, account, status, issue));
    }

    private String resolvedBusiness(String issue) throws Exception {
        return value("SELECT CAST(JSON_ARRAY(status,proposed_by,proposed_on,title,problem_html,solution_html,"
                + "custom_integration_type,product_id,integration_project_id) AS CHAR) FROM t_issue WHERE id=" + issue);
    }

    private String insertUser(String name, String status) throws Exception {
        return insertUser(name, status, status.equals("ACTIVE"));
    }

    private String insertUser(String name, String status, boolean passwordSet) throws Exception {
        String number = ("TEST-" + UUID.randomUUID()).toUpperCase(Locale.ROOT);
        try (var insert = db.prepareStatement("""
                INSERT INTO t_user(user_no,display_name,department_id,password_hash,status,is_system_admin,create_time,update_time)
                SELECT ?, ?, id, ?, ?, 0, UTC_TIMESTAMP(3), UTC_TIMESTAMP(3) FROM t_department WHERE dept_no='ROOT'
                """)) {
            insert.setString(1, number);
            insert.setString(2, name);
            insert.setString(3, passwordSet ? new BCryptPasswordEncoder().encode(password) : null);
            insert.setString(4, status);
            assertThat(insert.executeUpdate()).isOne();
        }
        return value("SELECT id FROM t_user WHERE user_no='" + number + "'");
    }

    private void addParticipant(String issue, String user, String role) throws Exception {
        execute("INSERT INTO t_issue_participant(issue_id,user_id,role,create_time) VALUES ("
                + issue + "," + user + ",'" + role + "',UTC_TIMESTAMP(3))");
    }

    private String loginReader() throws Exception {
        String user = insertUser(tag + "可读", "ACTIVE");
        return login(value("SELECT user_no FROM t_user WHERE id=" + user), password, 200);
    }

    private String login(String username, String attempt, int status) throws Exception {
        return api("POST", "/auth/login", Map.of("userNo", username, "password", attempt), status)
                .path("accessToken").asText();
    }

    private String loginAnotherAdmin() throws Exception {
        String user = insertUser(tag + "另一个同步管理员", "ACTIVE");
        execute("UPDATE t_user SET is_system_admin=1 WHERE id=" + user);
        return api("POST", "/auth/login", Map.of("userNo", value("SELECT user_no FROM t_user WHERE id=" + user),
                "password", password), 200).path("accessToken").asText();
    }

    private JsonNode assign(String issue, String owner) throws Exception {
        return api("POST", "/issues/" + issue + "/transitions", Map.of("version", issueVersion(issue),
                "action", "ASSIGN", "participants", List.of(Map.of("userId", owner, "role", "OWNER"))), 200);
    }

    private void resolveManualIssue(String issue) throws Exception {
        String owner = value("SELECT id FROM t_user WHERE user_no='" + account + "'");
        assign(issue, owner);
        String path = "/issues/" + issue;
        String transition = path + "/transitions";
        api("POST", transition, Map.of("version", issueVersion(issue), "action", "RESOLVE", "solutionHtml", "<br>"), 422);
        var resolve = Map.of("version", issueVersion(issue), "action", "RESOLVE", "solutionHtml", "<p>已解决</p>");
        var done = api("POST", transition, resolve, 200);
        assertThat(done.path("status").asText()).isEqualTo("RESOLVED");
        assertThat(done.path("resolvedBy").asText()).isEqualTo(owner);
        assertThat(done.path("solutionHtml").asText()).contains("已解决");
        assertThat(done.path("transitions").size()).isEqualTo(2);
        api("POST", path, Map.of("version", issueVersion(issue), "solutionHtml", "其它内容"), 409);
        var returned = api("POST", transition, Map.of("version", issueVersion(issue), "action", "RETURN", "reason", "补充验收"), 200);
        assertThat(returned.path("status").asText()).isEqualTo("IN_PROGRESS");
        api("POST", transition, Map.of("version", issueVersion(issue), "action", "RESOLVE", "solutionHtml", "<p>已补充</p>"), 200);
        var closed = api("POST", transition, Map.of("version", issueVersion(issue), "action", "CLOSE"), 200);
        assertThat(closed.path("status").asText()).isEqualTo("CLOSED");
        assertThat(closed.path("closedOn").asText()).matches("[0-9]{4}-[0-9]{2}-[0-9]{2}");
        assertThat(closed.path("actualCompletionDate").isNull()).isTrue();
        assertThat(closed.path("transitions").size()).isEqualTo(5);
    }

    private ObjectNode workOrder(String label) {
        return JSON.createObjectNode().put("customIntegrationType", label + "定制").put("oaTaskType", label + "任务")
                .put("codeOrStructureChange", label + "代码").put("operationsSelfHandling", label + "运维")
                .put("requiredCompletionDate", label.equals("初始") ? "2026-11-30" : "2026-12-01")
                .put("expectedCompletionDate", label.equals("初始") ? "2026-12-05" : "2026-12-07");
    }

    private void assertWorkOrder(JsonNode actual, String label) {
        workOrder(label).fields().forEachRemaining(field -> assertThat(actual.get(field.getKey())).isEqualTo(field.getValue()));
    }

    private String createWithNumber(String no) throws Exception {
        String priority = api("GET", "/oa-sync/settings", null, 200).path("priorityItemId").asText();
        String id = api("POST", "/issues", Map.of("priorityItemId", priority, "type", "REQUIREMENT",
                "title", "测试编号占用", "problemHtml", "<p>工单占用编号</p>"), 200).path("id").asText();
        execute("UPDATE t_issue SET issue_no='" + no + "' WHERE id=" + id);
        return id;
    }

    private String uploadSolutionImage() throws Exception {
        Path png = work.resolve("solution.png");
        javax.imageio.ImageIO.write(new java.awt.image.BufferedImage(2, 2, java.awt.image.BufferedImage.TYPE_INT_RGB),
                "png", png.toFile());
        String boundary = "prdmanage-oa-solution";
        String intro = "--" + boundary + "\r\nContent-Disposition: form-data; name=\"uploadPurpose\"\r\n\r\n"
                + "ISSUE_SOLUTION_IMAGE\r\n--" + boundary + "\r\nContent-Disposition: form-data; name=\"file\"; "
                + "filename=\"solution.png\"\r\nContent-Type: image/png\r\n\r\n";
        var body = HttpRequest.BodyPublishers.concat(HttpRequest.BodyPublishers.ofString(intro),
                HttpRequest.BodyPublishers.ofFile(png), HttpRequest.BodyPublishers.ofString("\r\n--" + boundary + "--\r\n"));
        var request = HttpRequest.newBuilder(URI.create(base + "/api/files/uploads"))
                .header("Authorization", "Bearer " + token).header("Content-Type", "multipart/form-data; boundary=" + boundary)
                .timeout(Duration.ofSeconds(15)).POST(body).build();
        var response = http.send(request, HttpResponse.BodyHandlers.ofByteArray());
        assertThat(response.statusCode()).isEqualTo(200);
        return JSON.readTree(response.body()).path("data").path("fileId").asText();
    }

    private void execute(String query) throws Exception {
        try (var sql = db.createStatement()) {
            sql.executeUpdate(query);
        }
    }

    private String value(String query) throws Exception {
        try (var sql = db.createStatement(); var rs = sql.executeQuery(query)) {
            assertThat(rs.next()).isTrue();
            return rs.getString(1);
        }
    }

    private String sequence(String key) throws Exception {
        return value("SELECT next_value FROM t_number_sequence WHERE sequence_key='" + key + "'");
    }

    private int committed(String run) throws Exception {
        return Integer.parseInt(value("SELECT created_count+updated_count+unchanged_count+failed_count FROM t_oa_sync_run WHERE id=" + run));
    }

    private void assertCounts(String run, int created, int updated, int unchanged, int failed) throws Exception {
        assertThat(value("SELECT CONCAT_WS(',',created_count,updated_count,unchanged_count,failed_count) FROM t_oa_sync_run WHERE id=" + run))
                .isEqualTo("%d,%d,%d,%d".formatted(created,updated,unchanged,failed));
    }

    private String start() throws Exception {
        String run = api("POST", "/oa-sync/runs", null, 202).path("runId").asText();
        assertThat(run).matches("[1-9][0-9]*");
        return run;
    }

    private void cancel(String run) throws Exception {
        api("POST", "/oa-sync/runs/" + run + "/cancel", null, 200);
    }

    private JsonNode awaitStatus(String run, String status) throws Exception {
        waitFor("batch " + run + " terminal state", () -> value("SELECT finished_at FROM t_oa_sync_run WHERE id=" + run) != null);
        var result = api("GET", "/oa-sync/runs/" + run, null, 200);
        assertThat(result.path("status").asText()).as(result.toString()).isEqualTo(status);
        return result;
    }

    private void rejectWrite(String method, String path, Object body) throws Exception {
        assertThat(api(method, path, body, 409).path("errorCode").asText()).as(path).isEqualTo("OA_SOURCE_READ_ONLY");
    }

    private void rejectIssueEdit(String id, Object body) throws Exception {
        String before = issueVersion(id);
        rejectWrite("POST", "/issues/" + id, body);
        assertThat(issueVersion(id)).isEqualTo(before);
    }

    // Reconstruct pre-upgrade values directly in the dedicated test schema. No legacy write API is available.
    private void legacyFlag(String id, String field) throws Exception {
        execute("UPDATE t_issue_oa_source SET mapping_values=JSON_SET(mapping_values,'$." + field
                + "',CAST('true' AS JSON)) WHERE issue_id=" + id);
    }

    private JsonNode legacyAssignment(String id, String owner) throws Exception {
        String version = issueVersion(id);
        rejectWrite("POST", "/issues/" + id + "/transitions", Map.of("version", version, "action", "ASSIGN",
                "participants", List.of(Map.of("userId", owner, "role", "OWNER"))));
        assertThat(issueVersion(id)).isEqualTo(version);
        addParticipant(id, owner, "OWNER");
        legacyFlag(id, "ownersConfirmed");
        execute("UPDATE t_issue SET status='IN_PROGRESS',assigned_by=" + owner
                + ",assigned_at=UTC_TIMESTAMP(3),version=version+1 WHERE id=" + id);
        return api("GET", "/issues/" + id, null, 200);
    }

    private JsonNode api(String method, String path, Object data, int expected) throws Exception {
        var response = request(method, path, data);
        var json = JSON.readTree(response.body());
        assertThat(response.statusCode()).as(path + " " + json.path("message").asText()).isEqualTo(expected);
        return json.path("data");
    }

    private HttpResponse<byte[]> request(String method, String path, Object data) throws Exception {
        var body = data == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofByteArray(JSON.writeValueAsBytes(data));
        var builder = HttpRequest.newBuilder(URI.create(base + "/api" + path)).timeout(Duration.ofSeconds(15))
                .header("Content-Type", "application/json").method(method, body);
        if (token != null) builder.header("Authorization", "Bearer " + token);
        return http.send(builder.build(), HttpResponse.BodyHandlers.ofByteArray());
    }

    private void startApp(boolean holdWorker) throws Exception {
        Path port = work.resolve("port");
        Files.deleteIfExists(port);
        var builder = new ProcessBuilder(Path.of(System.getProperty("java.home"), "bin", "java").toString(), "-cp",
                System.getProperty("surefire.test.class.path", System.getProperty("java.class.path")),
                Child.class.getName(), work.toString(), Boolean.toString(holdWorker));
        builder.environment().put("PRD_OA_ALLOWED_URLS", endpoint());
        builder.environment().put("PRD_REDIS_PREFIX", "oa-it-" + tag + ":");
        builder.environment().put("PRD_FILES_ROOT", work.resolve("files").toString());
        // On Windows a child file redirect can still hold the JUnit temp directory open at teardown.
        // Continuously drain the pipe (including during startup) without creating an inherited file handle.
        var startupLog = new ByteArrayOutputStream();
        app = builder.redirectErrorStream(true).start();
        var child = app;
        // A blocking Windows pipe should not compete for virtual-thread carriers during test teardown.
        outputReader = Thread.ofPlatform().name("oa-test-child-output").daemon(true).start(() -> {
            try (var output = child.getInputStream()) {
                output.transferTo(startupLog);
            } catch (IOException ex) {
                // A forced shutdown may close the pipe before the reader reaches EOF.
                if (child.isAlive()) startupLog.writeBytes(ex.toString().getBytes(StandardCharsets.UTF_8));
            }
        });
        waitFor("child server startup", () -> {
            if (!app.isAlive()) {
                outputReader.join(5000);
                throw new AssertionError(startupLog.toString(StandardCharsets.UTF_8));
            }
            return Files.exists(port) && !Files.readString(port).isBlank();
        });
        base = "http://127.0.0.1:" + Files.readString(port);
        token = null;
        token = api("POST", "/auth/login", Map.of("userNo", account, "password", password), 200).path("accessToken").asText();
    }

    private void killApp() throws Exception {
        if (app != null) {
            if (app.isAlive()) app.destroyForcibly();
            assertThat(app.waitFor(10, TimeUnit.SECONDS)).as("OA child stopped").isTrue();
            app = null;
        }
        if (outputReader != null) {
            outputReader.join(15000);
            assertThat(outputReader.isAlive()).as("OA child output drained").isFalse();
            outputReader = null;
        }
    }

    interface Condition { boolean satisfied() throws Exception; }

    private static void waitFor(String label, Condition condition) throws Exception {
        long deadline = System.nanoTime() + Duration.ofSeconds(30).toNanos();
        while (!condition.satisfied()) {
            if (System.nanoTime() > deadline) throw new AssertionError("Timed out waiting for " + label);
            Thread.sleep(30);
        }
    }

    public static class Child {
        public static void main(String[] args) throws Exception {
            var context = (ServletWebServerApplicationContext) SpringApplication.run(PrdManageApplication.class, "--server.port=0");
            Path dir = Path.of(args[0]);
            if (Boolean.parseBoolean(args[1])) {
                context.getBean("oaSyncExecutor", ExecutorService.class).submit(() -> {
                    while (!Files.exists(dir.resolve("release"))) Thread.sleep(20);
                    return null;
                });
            }
            Files.writeString(dir.resolve("port"), String.valueOf(context.getWebServer().getPort()));
        }
    }
}
