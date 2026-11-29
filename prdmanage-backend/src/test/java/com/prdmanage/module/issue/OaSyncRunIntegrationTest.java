package com.prdmanage.module.issue;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.prdmanage.PrdManageApplication;
import com.sun.net.httpserver.HttpServer;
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
        api("PUT", "/oa-sync/settings", Map.of("enabled", true, "endpointUrl", endpoint(),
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
        api("PUT", "/issues/" + issue, Map.of("version", version, "title", "人工标题"), 200);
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
        var edited = api("PUT", "/products/hardware/" + hardware.path("id").asText(),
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
        var archive = api("GET", "/users/" + id, null, 200);
        assertThat(archive.path("userNo").asText()).isEqualTo(login);
        assertThat(archive.path("status").asText()).isEqualTo("ACTIVE");
        assertThat(archive.path("passwordSet").asBoolean()).isFalse();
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
            api("PUT", "/auth/password", Map.of("currentPassword", replacement, "newPassword", password), 200);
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
        var closed = assertLifecycle("CLOSE", "CLOSED", "2026-11-24");
        assertThat(closed.path("participants").size()).isEqualTo(2);
        closed.path("participants").forEach(person -> assertThat(person.path("role").asText()).isEqualTo("OWNER"));
        assertThat(closed.path("closedOn").isNull()).isTrue();
        assertLifecycleAudit(sourceIssue("CLOSE"), run, null, "CLOSED", null, "2026-11-24");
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
        closed.put("WENTCLGCS", tag + "新待激活工程师");
        String resolvedVersion = issueVersion(resolvedId);
        String replay = start();
        awaitStatus(replay, "SUCCEEDED");
        assertCounts(replay, 0, 2, 0, 0);
        var reopened = assertLifecycle("V2C", "IN_PROGRESS", null);
        assertThat(reopened.path("closedOn").asText()).isEqualTo("2026-11-25");
        assertThat(reopened.path("participants").get(0).path("userId").asText()).isEqualTo(owner);
        assertThat(assertLifecycle("V2R", "IN_PROGRESS", null).path("resolvedOn").asText()).isEqualTo("2026-11-20");
        assertThat(Long.parseLong(issueVersion(closedId))).isEqualTo(Long.parseLong(version) + 1);
        assertThat(Long.parseLong(issueVersion(resolvedId))).isEqualTo(Long.parseLong(resolvedVersion) + 1);
        assertLifecycleAudit(closedId, replay, "CLOSED", "IN_PROGRESS", "2026-11-24", null);
        assertLifecycleAudit(resolvedId, replay, "RESOLVED", "IN_PROGRESS", null, null);
        var reviewed = List.of(issueVersion(closedId), issueVersion(resolvedId));
        String repeat = start();
        awaitStatus(repeat, "SUCCEEDED");
        assertCounts(repeat, 0, 0, 2, 0);
        assertThat(List.of(issueVersion(closedId), issueVersion(resolvedId))).isEqualTo(reviewed);
        System.out.printf("V05 v2 reopen=%s repeat=%s%n", replay, repeat);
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
        api("PUT", "/issues/" + issue, clear, 200);
        input.put("XIANGXMS", "来源修订");
        awaitStatus(start(), "SUCCEEDED");
        assertThat(value(query)).isEqualTo("1");
        String manual = value("SELECT id FROM t_product WHERE product_no='" + tag + "人工'");
        api("PUT", "/issues/" + issue, Map.of("version", value(versionQuery), "productId", manual), 200);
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
    void protectsActiveOwnersAndValidFieldsDuringReplay() throws Exception {
        Files.createFile(work.resolve("release"));
        var input = mappedRow("OWNER", "工程师验收", "客户");
        insertUser(tag + "工程师甲OWNER", "ACTIVE");
        rows = List.of(input);
        awaitStatus(start(), "SUCCEEDED");
        String issue = sourceIssue("OWNER");
        execute("UPDATE t_issue SET status='IN_PROGRESS' WHERE id=" + issue);
        input.put("WENTCLGCS", tag + "候选待激活");
        input.put("DINGZHIDJLX", "长".repeat(121));
        input.put("YUJJCRQ", "2026/02/30 10:00");
        awaitStatus(start(), "SUCCEEDED");
        var detail = api("GET", "/issues/" + issue, null, 200);
        assertThat(detail.path("participants").toString()).contains(tag + "工程师甲OWNER", "\"status\":\"ACTIVE\"");
        assertThat(detail.path("customIntegrationType").asText()).isEqualTo("协议对接");
        assertThat(detail.path("requiredCompletionDate").asText()).isEqualTo("2026-11-30");
        assertThat(value("SELECT pending_conflict FROM t_issue_oa_source WHERE issue_id=" + issue)).isEqualTo("1");
        assertThat(value("SELECT COUNT(*) FROM t_user WHERE display_name='" + tag + "候选待激活'")).isEqualTo("0");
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
        var assigned = assign(issue, actor);
        assertThat(assigned.path("participants").get(0).path("userId").asText()).isEqualTo(actor);
        input.put("WENTCLGCS", tag + "另一位启用工程师");
        insertUser(tag + "另一位启用工程师", "ACTIVE");
        awaitStatus(start(), "SUCCEEDED");
        var detail = api("GET", "/issues/" + issue, null, 200);
        assertThat(detail.path("participants").size()).isOne();
        assertThat(detail.path("participants").get(0).path("userId").asText()).isEqualTo(actor);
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
        var omitted = api("PUT", path, Map.of("version", issueVersion(issue), "title", "仅改标题"), 200);
        assertWorkOrder(omitted, "初始");
        assertThat(omitted.path("solutionHtml").asText()).isEqualTo(saved.path("solutionHtml").asText());
        var update = workOrder("更新").put("version", issueVersion(issue)).put("solutionHtml", "<p><br></p>");
        update.putArray("solutionImageFileIds");
        var updated = api("PUT", path, update, 200);
        assertWorkOrder(updated, "更新");
        assertThat(updated.path("solutionHtml").isNull()).isTrue();
        assertThat(updated.path("resolvedBy").isNull()).isTrue();
        assertThat(updated.path("status").asText()).isEqualTo("UNASSIGNED");
        assertThat(value("SELECT state FROM t_file WHERE id=" + image)).isEqualTo("UNBOUND");
        assertThat(api("PUT", path, update, 409).path("errorCode").asText()).isNotBlank();
        var invalid = workOrder("错误").put("version", issueVersion(issue)).put("requiredCompletionDate", "2026-02-30");
        assertThat(api("PUT", path, invalid, 422).path("fieldErrors").has("requiredCompletionDate")).isTrue();
        invalid.put("requiredCompletionDate", "2026-11-30").put("codeOrStructureChange", "长".repeat(121));
        assertThat(api("PUT", path, invalid, 422).path("fieldErrors").has("codeOrStructureChange")).isTrue();
        var clear = JSON.createObjectNode().put("version", issueVersion(issue));
        workOrder("更新").fieldNames().forEachRemaining(clear::putNull);
        var cleared = api("PUT", path, clear, 200);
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
        api("PUT", customerPath, correction, 200);
        assertThat(api("GET", "/issues/" + issue, null, 200).path("version").asText()).isNotEqualTo(version);
        api("PUT", customerPath, correction, 409);
        String adminToken = token;
        try {
            token = null;
            api("GET", sourcePath, null, 401);
            token = loginReader();
            var visible = api("GET", sourcePath, null, 200);
            api("POST", sourcePath + "/acknowledge", Map.of("contentHash", visible.path("contentHash").asText()), 200);
            api("PUT", customerPath, correction, 403);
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
                + " AND actor_id=(SELECT id FROM t_user WHERE user_no='" + account + "')")).isEqualTo("2");
        System.out.printf("V03 queued=%s crash=%s replay=%s stopped=%s committed=%d%n", queued, interrupted, replay, stopped, done);
    }

    private boolean enteredGate() throws Exception {
        return value("SELECT IS_USED_LOCK('" + tag + "entered')") != null;
    }

    private void installBlock(String suffix) throws Exception {
        assertThat(value("SELECT GET_LOCK('" + tag + "',0)")).isEqualTo("1");
        installTrigger("IF NEW.danh='" + tag + suffix + "' THEN DO GET_LOCK('" + tag + "entered',0); "
                + "DO GET_LOCK('" + tag + "',45); DO RELEASE_LOCK('" + tag + "'); "
                + "DO RELEASE_LOCK('" + tag + "entered'); END IF;");
    }

    private void installTrigger(String condition) throws Exception {
        trigger = "oa_it_" + tag;
        try (var sql = db.createStatement()) {
            sql.execute("CREATE TRIGGER " + trigger + " BEFORE INSERT ON t_issue_oa_source FOR EACH ROW BEGIN " + condition + " END");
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

    private void assertArchiveCounts(String suffix, String count) throws Exception {
        String project = tag + "客户 " + suffix;
        String product = tag + "型号" + suffix;
        String requester = tag + "申请人" + suffix;
        assertThat(value("SELECT COUNT(*) FROM t_user WHERE display_name='" + requester
                + "' AND status='ACTIVE' AND password_hash IS NULL AND is_system_admin=0"
                + " AND REGEXP_LIKE(user_no,'^[a-z0-9]+$','c')"))
                .isEqualTo(count);
        assertThat(value("SELECT COUNT(*) FROM t_user WHERE display_name IN ('" + tag + "工程师甲" + suffix + "','"
                + tag + "工程师乙" + suffix + "') AND REGEXP_LIKE(user_no,'^[a-z0-9]+$','c')"))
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
        assertThat(value("SELECT mapping_version FROM t_issue_oa_source WHERE issue_id=" + issue)).isEqualTo("3");
        return detail;
    }

    private void assertPendingConflict(String issue, String expected) throws Exception {
        assertThat(value("SELECT pending_conflict FROM t_issue_oa_source WHERE issue_id=" + issue)).isEqualTo(expected);
    }

    private void assertLifecycleAudit(String issue, String run, String before, String after,
                                      String dateBefore, String dateAfter) throws Exception {
        String audit = value("SELECT change_summary FROM t_operation_log WHERE target_type='ISSUE' AND target_id="
                + issue + " AND change_summary->>'$.runId'='" + run + "'");
        var summary = JSON.readTree(audit);
        assertThat(summary.path("runId").asText()).isEqualTo(run);
        assertThat(summary.path("statusBefore").asText(null)).isEqualTo(before);
        assertThat(summary.path("statusAfter").asText()).isEqualTo(after);
        assertThat(summary.path("actualCompletionDateBefore").asText(null)).isEqualTo(dateBefore);
        assertThat(summary.path("actualCompletionDateAfter").asText(null)).isEqualTo(dateAfter);
    }

    private void simulateV5(String issue, String suffix, String status) throws Exception {
        execute("UPDATE t_issue_oa_source SET mapping_version=1,mapping_values=NULL WHERE issue_id=" + issue);
        execute("""
                UPDATE t_issue SET issue_no='HIST-%s',proposed_on=CURRENT_DATE,
                    proposed_by=(SELECT id FROM t_user WHERE user_no='%s'),custom_integration_type=NULL,
                    oa_task_type=NULL,code_or_structure_change=NULL,operations_self_handling=NULL,
                    required_completion_date=NULL,solution_html=NULL,status='%s'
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
        api("PUT", path, Map.of("version", issueVersion(issue), "solutionHtml", "其它内容"), 409);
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
                .put("requiredCompletionDate", label.equals("初始") ? "2026-11-30" : "2026-12-01");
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
        app = builder.redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.appendTo(work.resolve("child.log").toFile())).start();
        waitFor("child server startup", () -> {
            if (!app.isAlive()) throw new AssertionError(Files.readString(work.resolve("child.log")));
            return Files.exists(port) && !Files.readString(port).isBlank();
        });
        base = "http://127.0.0.1:" + Files.readString(port);
        token = null;
        token = api("POST", "/auth/login", Map.of("userNo", account, "password", password), 200).path("accessToken").asText();
    }

    private void killApp() throws Exception {
        if (app != null && app.isAlive()) {
            app.destroyForcibly();
            assertThat(app.waitFor(10, TimeUnit.SECONDS)).isTrue();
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
