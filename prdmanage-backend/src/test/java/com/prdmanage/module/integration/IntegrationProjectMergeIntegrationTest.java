package com.prdmanage.module.integration;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.prdmanage.common.BusinessClock;
import com.prdmanage.common.CurrentUser;
import com.prdmanage.module.access.ObjectKey;
import com.prdmanage.module.access.ObjectScopePolicy;
import com.prdmanage.module.access.TargetType;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.StreamSupport;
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
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

@EnabledIfEnvironmentVariable(named = "PRD_MERGE_ANALYTICS_IT", matches = "true")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@DirtiesContext
class IntegrationProjectMergeIntegrationTest {
    private static final String SCHEMA = "prdmanage_merge_it";
    private static final String PROJECTS = "/integration-projects";
    private static final String PRIVATE_CONTACT = "测试联系信息";
    private static final String PRIVATE_ADDRESS = "测试详细地址";
    private static final String PRIVATE_PHONE = "057400000000";
    private static final String PRIVATE_EMAIL = "synthetic@example.invalid";
    private static final String PRIVATE_COMMENT = "测试评论正文";
    private static final LocalDate DAY = LocalDate.of(2028, 2, 29);
    private static Path files;

    @Autowired JdbcClient jdbc;
    @Autowired ObjectMapper json;
    @Autowired TestScope scope;
    @LocalServerPort int port;

    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build();
    private final String password = UUID.randomUUID().toString();
    private String admin;
    private String reader;
    private String adminId;
    private String readerId;
    private String categoryId;

    @DynamicPropertySource
    static void isolatedWorkspace(DynamicPropertyRegistry properties) throws IOException {
        assertThat(System.getenv("PRD_DB_NAME")).isEqualTo(SCHEMA);
        int mysql = isolatedPort("PRD_DB_PORT", 13327);
        int redis = isolatedPort("PRD_REDIS_PORT", 16327);
        files = Files.createTempDirectory("prdmanage-merge-it-");
        String prefix = "merge-it-" + UUID.randomUUID() + ":";
        properties.add("spring.datasource.url", () -> "jdbc:mysql://127.0.0.1:" + mysql + "/" + SCHEMA
                + "?connectionTimeZone=UTC&forceConnectionTimeZoneToSession=true");
        properties.add("spring.data.redis.host", () -> "127.0.0.1");
        properties.add("spring.data.redis.port", () -> redis);
        properties.add("prdmanage.redis-prefix", () -> prefix);
        properties.add("prdmanage.files.root", files::toString);
        properties.add("prdmanage.files.cleanup-interval", () -> "PT24H");
    }

    private static int isolatedPort(String key, int workspacePort) {
        assertThat(System.getenv(key)).as(key + " 隔离端口").matches("[1-9][0-9]{0,4}");
        int port = Integer.parseInt(System.getenv(key));
        assertThat(port).isBetween(1024, 65535).isNotEqualTo(workspacePort);
        return port;
    }

    @BeforeAll
    void prepare() throws Exception {
        assertThat(value("SELECT DATABASE()")).isEqualTo(SCHEMA);
        assertThat(value("SELECT COUNT(*) FROM t_issue")).isEqualTo("0");
        String hash = new BCryptPasswordEncoder().encode(password);
        adminId = makeUser("MERGE-ADMIN", true, hash);
        readerId = makeUser("MERGE-USER", false, hash);
        admin = login("MERGE-ADMIN");
        reader = login("MERGE-USER");
        categoryId = value("SELECT id FROM t_dictionary_item WHERE item_code='OA_UNCLASSIFIED'");
    }

    @AfterAll
    void removeFiles() throws IOException {
        if (files == null) return;
        try (var paths = Files.walk(files)) {
            for (Path path : paths.sorted(Comparator.reverseOrder()).toList()) Files.delete(path);
        }
    }

    @Test
    void migratesProjectsAndCollaborationAsAnOrdinaryUser() throws Exception {
        var target = project("合|并主馆", "共同　别名");
        var a = project("合并分馆甲", "共同 别名｜甲馆别名");
        var b = project("合并分馆乙", "乙馆别名");
        jdbc.sql("UPDATE t_integration_project SET status='ACCEPTED',accepted_on='2028-02-29' WHERE id=:id")
                .param("id", target.id()).update();
        var linked = relatedRecords(target, a, b);
        String presales = relatedPresales(a);
        var document = addDocument(a);
        var thread = addThread(a);
        String preview = PROJECTS + "/merge-preview?ids=" + a.id() + "&ids=" + target.id()
                + "&ids=" + a.id() + "&ids=" + b.id();
        assertPreview(api("GET", preview, null, reader, 200), target, a, b);

        // The merge must fail first with both OA links, then for the remaining link,
        // then even when only its pinned source mapping references a merged project.
        var sources = List.of(target, a, b);
        assertError(merge(target, sources, reader, 409), "DEPENDENCY_EXISTS", null);
        assertThat(value("SELECT mapping_values->>'$.projectId' FROM t_issue_oa_source WHERE issue_id=" + linked.issue()))
                .isEqualTo(a.id());
        assertThat(value("SELECT integration_project_id FROM t_issue WHERE id=" + linked.secondIssue())).isEqualTo(b.id());
        jdbc.sql("DELETE FROM t_issue_oa_source WHERE issue_id=?").param(linked.issue()).update();
        assertError(merge(target, sources, reader, 409), "DEPENDENCY_EXISTS", null);
        jdbc.sql("UPDATE t_presales_support SET integration_project_id=NULL WHERE id=?").param(presales).update();
        assertError(merge(target, sources, reader, 409), "DEPENDENCY_EXISTS", null);
        assertThat(value("SELECT mapping_values->>'$.projectId' FROM t_presales_oa_source WHERE support_id=" + presales))
                .isEqualTo(a.id());
        assertThat(value("SELECT integration_project_id FROM t_issue WHERE id=" + linked.issue())).isEqualTo(a.id());
        // Switch only this dedicated fixture to the non-OA control group.
        jdbc.sql("DELETE FROM t_presales_oa_source WHERE support_id=?").param(presales).update();
        jdbc.sql("UPDATE t_presales_support SET integration_project_id=? WHERE id=?").params(a.id(), presales).update();
        var result = merge(target, sources, reader, 200);
        assertThat(result.path("mergedCount").asInt()).isEqualTo(2);
        assertThat(result.path("migratedIssues").asInt()).isEqualTo(2);
        assertThat(result.path("migratedPresalesSupports").asInt()).isOne();
        for (String count : List.of("migratedTasks", "migratedDevices", "migratedContacts", "migratedDocuments")) {
            assertThat(result.path(count).asInt()).isOne();
        }
        String expectedAliases = "合并主馆|合并分馆甲|合并分馆乙|共同　别名|甲馆别名|乙馆别名";
        assertThat(result.path("project").path("oaCustomerNames").asText()).isEqualTo(expectedAliases);
        assertThat(api("GET", target.path(), null, reader, 200).path("oaCustomerNames").asText()).isEqualTo(expectedAliases);
        assertThat(value("SELECT COUNT(*) FROM t_integration_project WHERE id IN (" + a.id() + "," + b.id() + ")"))
                .isEqualTo("0");
        assertThat(value("SELECT COUNT(*) FROM t_legacy_archive_number WHERE object_kind='PROJECT' AND object_id=" + b.id()))
                .isEqualTo("0");
        assertRelatedRecords(linked, target, a);
        assertPresalesMoved(presales, target);
        assertDocument(document, target);
        assertThread(thread, target);
        assertAudit(target, a, b, expectedAliases, linked, document, thread);
    }

    @Test
    void rejectsExcessAliasesDuplicateInputsArchivingAndStaleVersions() throws Exception {
        var a = project("合并校验甲", longAliases("甲"));
        var b = project("合并校验乙", longAliases("乙"));
        assertError(api("GET", preview(a, b), null, admin, 422), "VALIDATION_FAILED", "oaCustomerNames");
        assertError(merge(a, List.of(a, b), admin, 422), "VALIDATION_FAILED", "oaCustomerNames");
        assertError(merge(a, List.of(a, a), reader, 422), "VALIDATION_FAILED", "items");
        var main = project("状态校验主项目", "");
        var source = project("状态校验来源项目", "");
        var stale = new ProjectRef(source.id(), source.no(), "99");
        assertError(merge(main, List.of(main, stale), reader, 409), "VERSION_CONFLICT", null);
        jdbc.sql("UPDATE t_integration_project SET archived_at=UTC_TIMESTAMP(3),archived_by=:actor WHERE id=:id")
                .param("actor", adminId).param("id", source.id()).update();
        assertError(api("GET", preview(main, source), null, reader, 409), "OBJECT_ARCHIVED", null);
        assertError(merge(main, List.of(main, source), reader, 409), "OBJECT_ARCHIVED", null);
        for (var row : List.of(a, b, main, source)) {
            assertThat(api("GET", row.path(), null, reader, 200).path("version").asText()).isEqualTo(row.version());
            assertThat(value("SELECT COUNT(*) FROM t_operation_log WHERE action IN ('MERGE','MERGE_DELETE') AND target_id="
                    + row.id())).isEqualTo("0");
        }
    }

    @Test
    void ranksAllFiveDimensionsWithInclusiveWindowsAndMatchesIssueListAndExport() throws Exception {
        var integration = project("统计用归档集成项目", "");
        jdbc.sql("UPDATE t_integration_project SET archived_at=UTC_TIMESTAMP(3) WHERE id=:id")
                .param("id", integration.id()).update();
        var targets = analyticsObjects(integration);
        var dates = List.of(DAY.minusYears(1), DAY.minusYears(1).plusDays(1), DAY.minusMonths(3),
                DAY.minusMonths(3).plusDays(1), DAY, DAY.plusDays(1));
        for (int i = 0; i < dates.size(); i++) addRankingIssue("RANK-DATE-" + i, targets, dates.get(i));
        scope.hiddenIssue = Long.parseLong(addRankingIssue("RANK-HIDDEN-ISSUE", targets, DAY));
        var hidden = project("统计用不可访问项目", "");
        scope.hiddenTarget = Long.parseLong(hidden.id());
        addIssue("RANK-HIDDEN-TARGET", hidden.id(), null, null, null, null, DAY);
        scope.readerId = Long.parseLong(readerId);
        for (var target : targets) assertRanking(target);
        assertIntegrationTopTen(integration);
        assertError(api("GET", "/analytics/project-issues?projectType=INVALID", null, reader, 422),
                "VALIDATION_FAILED", "projectType");
        assertError(api("GET", "/analytics/product-issues?sortBy=INVALID", null, reader, 422),
                "VALIDATION_FAILED", "sortBy");
        assertError(api("GET", "/issues?proposedFrom=2028-02-29&proposedTo=2028-02-28", null, reader, 422),
                "VALIDATION_FAILED", "proposedTo");
        assertError(api("GET", "/issues?proposedTo=2027-02-29", null, reader, 422), "VALIDATION_FAILED", "proposedTo");
    }

    private void assertRanking(RankingTarget target) throws Exception {
        var periods = List.of(new RankingWindow("TOTAL", "totalCount", null, 6),
                new RankingWindow("LAST_YEAR", "lastYearCount", DAY.minusYears(1).plusDays(1), 4),
                new RankingWindow("LAST_3_MONTHS", "last3MonthsCount", DAY.minusMonths(3).plusDays(1), 2));
        for (var period : periods) {
            var response = api("GET", target.ranking() + "&sortBy=" + period.sort(), null, reader, 200);
            assertThat(response.path("businessDate").asText()).isEqualTo(DAY.toString());
            assertThat(response.path("lastYearFrom").asText()).isEqualTo("2027-03-01");
            assertThat(response.path("last3MonthsFrom").asText()).isEqualTo("2027-11-30");
            var row = rankingRow(response, target.id());
            assertThat(row.path("targetId").isTextual()).isTrue();
            assertThat(row.path("archivedOrDisabled").asBoolean()).isTrue();
            assertThat(row.path("targetName").asText()).isNotBlank();
            assertThat(row.path("totalCount").asInt()).isEqualTo(6);
            assertThat(row.path("lastYearCount").asInt()).isEqualTo(4);
            assertThat(row.path("last3MonthsCount").asInt()).isEqualTo(2);
            assertDrilldown(target, period, row.path(period.countKey()).asInt());
        }
        var adminResponse = api("GET", target.ranking(), null, admin, 200);
        assertThat(rankingRow(adminResponse, target.id()).path("totalCount").asInt()).isEqualTo(7);
    }

    private void assertDrilldown(RankingTarget target, RankingWindow window, int count) throws Exception {
        var filters = new java.util.LinkedHashMap<String, String>();
        filters.put(target.issueFilter(), target.id());
        if (window.from() != null) {
            filters.put("proposedFrom", window.from().toString());
            filters.put("proposedTo", DAY.toString());
        }
        String query = filters.entrySet().stream().map(entry -> entry.getKey() + "=" + entry.getValue()).collect(Collectors.joining("&"));
        var result = api("GET", "/issues?" + query, null, reader, 200);
        assertThat(count).isEqualTo(window.expected());
        assertThat(result.path("total").asInt()).isEqualTo(count);
        assertThat(result.path("items").size()).isEqualTo(count);
        var data = Map.of("filters", filters, "scope", "FILTERED_ALL", "format", "CSV");
        var request = request("/issues/exports", reader).header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofByteArray(json.writeValueAsBytes(data))).build();
        var export = http.send(request, HttpResponse.BodyHandlers.ofString());
        assertThat(export.statusCode()).isEqualTo(200);
        assertThat(export.body().lines().count()).isEqualTo(1L + count);
        assertThat(export.body()).doesNotContain("RANK-HIDDEN-ISSUE");
        if (window.sort().equals("LAST_YEAR")) {
            var planned = request("/exports", reader).header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofByteArray(json.writeValueAsBytes(
                            Map.of("resource", "issues", "filters", filters, "scope", "FILTERED_ALL", "format", "CSV"))))
                    .build();
            var response = http.send(planned, HttpResponse.BodyHandlers.ofString());
            assertThat(response.statusCode()).isEqualTo(200);
            assertThat(response.body()).isEqualTo(export.body());
        }
    }

    private void assertIntegrationTopTen(ProjectRef focus) throws Exception {
        for (int i = 0; i < 11; i++) {
            var project = project("排序并列项目 " + i, "");
            addIssue("RANK-TIE-" + i, project.id(), null, null, null, null, DAY);
        }
        var old = project("仅历史数据项目", "");
        addIssue("RANK-HISTORICAL", old.id(), null, null, null, null, DAY.minusYears(2));
        var result = api("GET", "/analytics/project-issues?sortBy=LAST_3_MONTHS", null, reader, 200).path("items");
        assertThat(result.size()).isEqualTo(10);
        assertThat(result.get(0).path("targetId").asText()).isEqualTo(focus.id());
        var ids = StreamSupport.stream(result.spliterator(), false).map(row -> row.path("targetId").asLong()).toList();
        assertThat(ids).doesNotContain(Long.parseLong(old.id()), scope.hiddenTarget);
        var ties = StreamSupport.stream(result.spliterator(), false).filter(row -> row.path("totalCount").asInt() == 1)
                .map(row -> row.path("targetId").asLong()).toList();
        assertThat(ties).isNotEmpty().isSorted();
        assertThat(rankingRow(api("GET", "/analytics/project-issues", null, admin, 200), focus.id())
                .path("totalCount").asInt()).isEqualTo(7);
    }

    private List<RankingTarget> analyticsObjects(ProjectRef integration) {
        jdbc.sql("""
                INSERT INTO t_rd_project(project_no,name,project_type,development_type,project_size,status,archived_at,create_time,update_time)
                VALUES('RANK-RD','归档研发项目','SOFTWARE','ITERATION','SMALL','CLOSED',UTC_TIMESTAMP(3),UTC_TIMESTAMP(3),UTC_TIMESTAMP(3))
                """).update();
        jdbc.sql("""
                INSERT INTO t_product(product_no,name,status,create_time,update_time)
                VALUES('RANK-HW','停用硬件产品','DISABLED',UTC_TIMESTAMP(3),UTC_TIMESTAMP(3))
                """).update();
        jdbc.sql("""
                INSERT INTO t_software_product(product_no,name,software_type,status,create_time,update_time)
                VALUES('RANK-SW','停用软件产品','PLATFORM','DISABLED',UTC_TIMESTAMP(3),UTC_TIMESTAMP(3))
                """).update();
        jdbc.sql("""
                INSERT INTO t_device_model(product_id,model_no,name,status,create_time,update_time)
                SELECT id,'RANK-MODEL','下架设备型号','OFF_SALE',UTC_TIMESTAMP(3),UTC_TIMESTAMP(3)
                FROM t_product WHERE product_no='RANK-HW'
                """).update();
        return List.of(
                new RankingTarget(integration.id(), "/analytics/project-issues?projectType=INTEGRATION_PROJECT", "integrationProjectId"),
                new RankingTarget(value("SELECT id FROM t_rd_project WHERE project_no='RANK-RD'"),
                        "/analytics/project-issues?projectType=RD_PROJECT", "rdProjectId"),
                new RankingTarget(value("SELECT id FROM t_product WHERE product_no='RANK-HW'"),
                        "/analytics/product-issues?productType=HARDWARE_PRODUCT", "productId"),
                new RankingTarget(value("SELECT id FROM t_software_product WHERE product_no='RANK-SW'"),
                        "/analytics/product-issues?productType=SOFTWARE_PRODUCT", "softwareProductId"),
                new RankingTarget(value("SELECT id FROM t_device_model WHERE model_no='RANK-MODEL'"),
                        "/analytics/product-issues?productType=DEVICE_MODEL", "deviceModelId"));
    }

    private String addRankingIssue(String no, List<RankingTarget> targets, LocalDate date) {
        return addIssue(no, targets.get(0).id(), targets.get(1).id(), targets.get(2).id(),
                targets.get(3).id(), targets.get(4).id(), date);
    }

    private static JsonNode rankingRow(JsonNode ranking, String id) {
        return StreamSupport.stream(ranking.path("items").spliterator(), false)
                .filter(row -> row.path("targetId").asText().equals(id)).findFirst().orElseThrow();
    }

    private String relatedPresales(ProjectRef source) throws Exception {
        jdbc.sql("""
                INSERT INTO t_presales_support(support_no,title,status,proposed_by,proposed_on,requirement_html,
                    integration_project_id,create_time,update_time)
                VALUES('MERGE-SER01','合并售前支持','UNASSIGNED',?,CURRENT_DATE(),'<p>验收售前支持</p>',?,NOW(),NOW())
                """).params(readerId, source.id()).update();
        String id = value("SELECT id FROM t_presales_support WHERE support_no='MERGE-SER01'");
        jdbc.sql("""
                INSERT INTO t_presales_oa_source(support_id,danh,raw_rows,synced_at,content_hash,applied_values,mapping_values)
                VALUES(:id,'MERGE-SER01',JSON_ARRAY(),UTC_TIMESTAMP(3),REPEAT('0',64),JSON_OBJECT(),
                       JSON_OBJECT('projectId',:project))
                """).param("id", id).param("project", source.id()).update();
        return id;
    }

    private void assertPresalesMoved(String id, ProjectRef target) throws Exception {
        assertThat(api("GET", "/presales-supports/" + id, null, reader, 200).path("integrationProjectId").asText())
                .isEqualTo(target.id());
        assertThat(value("SELECT COUNT(*) FROM t_presales_oa_source WHERE support_id=" + id)).isEqualTo("0");
        assertAuditIds(audit(target, "MERGE"), "presalesSupports", id);
    }

    private Linked relatedRecords(ProjectRef target, ProjectRef a, ProjectRef b) throws Exception {
        String issue = addIssue("MERGE-OA", a.id(), null, null, null, null, DAY);
        String secondIssue = addIssue("MERGE-MANUAL", b.id(), null, null, null, null, DAY.minusDays(1));
        jdbc.sql("""
                INSERT INTO t_issue_oa_source(issue_id,danh,raw_rows,synced_at,content_hash,applied_values,mapping_version,mapping_values)
                VALUES(:issue,'MERGE-OA',JSON_ARRAY(),UTC_TIMESTAMP(3),REPEAT('0',64),JSON_OBJECT(),2,
                       JSON_OBJECT('projectId',:project))
                """).param("issue", issue).param("project", a.id()).update();
        String retainedTask = task(target, "验收任务");
        String movedTask = task(a, "验收任务");
        String model = hardwareAndModel();
        var device = api("POST", a.path() + "/installed-devices", Map.of("name", "合并部署设备", "deviceModelId", model,
                "status", "ACTIVE", "warrantyDuration", 1, "warrantyUnit", "YEAR"), admin, 200);
        String deviceId = device.path("id").asText();
        jdbc.sql("UPDATE t_installed_device SET warranty_expires_on='2027-12-31' WHERE id=:id").param("id", deviceId).update();
        var contact = api("POST", a.path() + "/contacts", Map.of("name", PRIVATE_CONTACT, "phone", PRIVATE_PHONE,
                "email", PRIVATE_EMAIL, "officeAddress", PRIVATE_ADDRESS), admin, 200);
        jdbc.sql("INSERT INTO t_legacy_archive_number(object_kind,object_id,old_no,new_serial) VALUES('PROJECT',:id,'MERGE-OLD',9001)")
                .param("id", b.id()).update();
        return new Linked(issue, secondIssue, retainedTask, movedTask, deviceId, contact.path("id").asText());
    }

    private static void assertPreview(JsonNode rows, ProjectRef target, ProjectRef a, ProjectRef b) {
        assertThat(StreamSupport.stream(rows.spliterator(), false).map(row -> row.path("id").asText()).toList())
                .containsExactly(a.id(), target.id(), b.id());
        JsonNode source = rows.get(0);
        assertThat(source.path("version").isTextual()).isTrue();
        assertThat(source.path("createTime").asText()).isNotEmpty();
        for (String key : List.of("issueCount", "deviceCount", "taskCount", "documentCount", "contactCount", "presalesSupportCount")) {
            assertThat(source.path(key).asInt()).as(key).isOne();
        }
        assertThat(rows.get(1).path("taskCount").asInt()).isOne();
        assertThat(rows.get(2).path("issueCount").asInt()).isOne();
    }

    private void assertRelatedRecords(Linked data, ProjectRef target, ProjectRef source) throws Exception {
        for (String id : List.of(data.issue(), data.secondIssue())) {
            assertThat(api("GET", "/issues/" + id, null, reader, 200).path("integrationProjectId").asText())
                    .isEqualTo(target.id());
        }
        assertThat(value("SELECT COUNT(*) FROM t_issue_oa_source WHERE issue_id=" + data.issue())).isEqualTo("0");
        var original = api("GET", "/integration-tasks/" + data.retainedTask(), null, reader, 200);
        var moved = api("GET", "/integration-tasks/" + data.movedTask(), null, reader, 200);
        assertThat(original.path("taskNo").asText()).isEqualTo("验收任务");
        assertThat(moved.path("projectId").asText()).isEqualTo(target.id());
        assertThat(moved.path("taskNo").asText()).isEqualTo("验收任务~" + source.no());
        var device = api("GET", target.path() + "/installed-devices/" + data.device(), null, reader, 200);
        assertThat(device.path("warrantyExpiresOn").asText()).isEqualTo("2029-02-27");
        var contact = api("GET", target.path() + "/contacts/" + data.contact(), null, reader, 200);
        assertThat(contact.path("name").asText()).isEqualTo(PRIVATE_CONTACT);
        assertThat(contact.path("projectId").asText()).isEqualTo(target.id());
    }

    private ThreadRef addThread(ProjectRef source) throws Exception {
        String file = upload("COMMENT_ATTACHMENT", "评论附件", admin);
        String root = comment(source, "ROOT", null, readerId, file, admin);
        String reply = comment(source, "REPLY", root, adminId, null, reader);
        String grandchild = comment(source, "GRANDCHILD", reply, readerId, null, admin);
        var rootMessage = message(root, reader);
        var read = api("POST", "/inbox/" + rootMessage.path("id").asText() + "/read", null, reader, 200);
        return new ThreadRef(root, reply, grandchild, file, read, message(reply, admin), message(grandchild, reader));
    }

    private void assertThread(ThreadRef thread, ProjectRef target) throws Exception {
        String comments = target.path() + "/comments";
        var anchor = api("GET", comments + "/" + thread.grandchild() + "/anchor", null, reader, 200);
        var comment = anchor.path("comment");
        assertThat(comment.path("rootId").asText()).isEqualTo(thread.root());
        assertThat(comment.path("parentId").asText()).isEqualTo(thread.reply());
        assertThat(comment.path("depth").asInt()).isEqualTo(2);
        assertThat(StreamSupport.stream(anchor.path("ancestors").spliterator(), false)
                .map(item -> item.path("id").asText()).toList()).containsExactly(thread.root(), thread.reply());
        assertThat(api("GET", comments, null, reader, 200).path("items").get(0).path("attachments").get(0)
                .path("fileId").asText()).isEqualTo(thread.file());
        assertThat(value("SELECT COUNT(*) FROM t_comment_mention WHERE comment_id IN (" + thread.root() + ","
                + thread.reply() + "," + thread.grandchild() + ")")).isEqualTo("3");
        assertThat(value("SELECT state FROM t_file WHERE id=" + thread.file())).isEqualTo("BOUND");
        assertDownload("/files/" + thread.file() + "/content", "评论附件");
        assertInboxPreserved(thread.rootMessage(), message(thread.root(), reader), target.id());
        assertInboxPreserved(thread.replyMessage(), message(thread.reply(), admin), target.id());
        assertInboxPreserved(thread.grandchildMessage(), message(thread.grandchild(), reader), target.id());
        assertThat(message(thread.root(), reader).path("readAt").isTextual()).isTrue();
        assertThat(message(thread.grandchild(), reader).path("readAt").isNull()).isTrue();
    }

    private static void assertInboxPreserved(JsonNode before, JsonNode after, String targetId) {
        assertThat(after.path("targetId").asText()).isEqualTo(targetId);
        for (String field : List.of("id", "actorId", "commentId", "reasons", "createTime", "readAt")) {
            assertThat(after.path(field)).as(field).isEqualTo(before.path(field));
        }
    }

    private DocumentRef addDocument(ProjectRef source) throws Exception {
        String category = value("SELECT id FROM t_dictionary_item WHERE item_code='DELIVERY'");
        var doc = api("POST", "/documents", Map.of("targetType", "INTEGRATION_PROJECT", "targetId", source.id(),
                "name", "合并文档", "categoryItemId", category, "versionNo", "1.0",
                "fileId", upload("DOCUMENT_VERSION", "原始文档", admin), "clientRequestId", "MERGE-DOC-1"), admin, 200);
        String id = doc.path("id").asText();
        var next = api("POST", "/documents/" + id + "/versions", Map.of("version", doc.path("version").asText(),
                "versionNo", "2.0", "fileId", upload("DOCUMENT_VERSION", "更新文档", admin),
                "clientRequestId", "MERGE-DOC-2"), admin, 200);
        return new DocumentRef(id, doc.path("savedVersion").path("id").asText(), next.path("savedVersion").path("id").asText());
    }

    private void assertDocument(DocumentRef document, ProjectRef target) throws Exception {
        assertThat(value("SELECT target_id FROM t_document WHERE id=" + document.id())).isEqualTo(target.id());
        String path = "/documents/" + document.id() + "/versions/";
        assertDownload(path + document.previous() + "/download", "原始文档");
        assertDownload(path + document.current() + "/download", "更新文档");
    }

    private void assertAudit(ProjectRef target, ProjectRef a, ProjectRef b, String aliases, Linked linked,
                             DocumentRef doc, ThreadRef thread) throws Exception {
        var main = audit(target, "MERGE");
        assertThat(main.path("oaCustomerNames").path("before").asText()).isEqualTo("共同　别名");
        assertThat(main.path("oaCustomerNames").path("after").asText()).isEqualTo(aliases);
        assertThat(main.path("mergedProjects").size()).isEqualTo(2);
        assertAuditIds(main, "issues", linked.issue(), linked.secondIssue());
        assertAuditIds(main, "tasks", linked.movedTask());
        assertAuditIds(main, "devices", linked.device());
        assertAuditIds(main, "contacts", linked.contact());
        assertAuditIds(main, "documents", doc.id());
        assertAuditIds(main, "comments", thread.root(), thread.reply(), thread.grandchild());
        assertThat(main.path("taskRenames").get(0).path("before").asText()).isEqualTo("验收任务");
        assertThat(main.path("taskRenames").get(0).path("after").asText()).isEqualTo("验收任务~" + a.no());
        assertThat(main.path("deviceWarrantyChanges").get(0).path("before").asText()).isEqualTo("2027-12-31");
        assertThat(main.path("deviceWarrantyChanges").get(0).path("after").asText()).isEqualTo("2029-02-27");
        for (var source : List.of(a, b)) {
            var audit = audit(source, "MERGE_DELETE");
            assertThat(audit.path("targetProjectId").asText()).isEqualTo(target.id());
            assertThat(audit.path("targetProjectNo").asText()).isEqualTo(target.no());
            assertThat(audit.path("project").path("projectNo").asText()).isEqualTo(source.no());
            assertPrivate(audit);
        }
        assertPrivate(main);
    }

    private static void assertAuditIds(JsonNode main, String key, String... ids) {
        assertThat(main.path(key).path("count").asInt()).isEqualTo(ids.length);
        assertThat(StreamSupport.stream(main.path(key).path("ids").spliterator(), false)
                .map(JsonNode::textValue).toList()).containsExactlyInAnyOrder(ids);
    }

    private static void assertPrivate(JsonNode audit) {
        assertThat(audit.toString()).doesNotContain(PRIVATE_PHONE, PRIVATE_EMAIL, PRIVATE_ADDRESS, PRIVATE_COMMENT, PRIVATE_CONTACT);
    }

    private JsonNode audit(ProjectRef project, String action) throws IOException {
        var row = jdbc.sql("SELECT change_summary,request_id,actor_id FROM t_operation_log WHERE target_id=:id AND action=:action")
                .param("id", project.id()).param("action", action).query((rs, index) -> {
                    assertThat(rs.getString("request_id")).isNotBlank();
                    assertThat(rs.getString("actor_id")).isEqualTo(readerId);
                    return rs.getString("change_summary");
                }).single();
        return json.readTree(row);
    }

    private String comment(ProjectRef project, String key, String parent, String mention, String file, String token) throws Exception {
        var body = json.createObjectNode().put("clientRequestId", "MERGE-COMMENT-" + key).put("parentId", parent);
        var segments = body.putArray("body");
        segments.addObject().put("type", "text").put("text", PRIVATE_COMMENT);
        segments.addObject().put("type", "mention").put("userId", mention);
        if (file != null) body.putArray("attachmentFileIds").add(file);
        return api("POST", project.path() + "/comments", body, token, 200).path("id").asText();
    }

    private JsonNode message(String comment, String token) throws Exception {
        var items = api("GET", "/inbox", null, token, 200).path("items");
        return StreamSupport.stream(items.spliterator(), false)
                .filter(item -> comment.equals(item.path("commentId").asText())).findFirst().orElseThrow();
    }

    private String task(ProjectRef project, String no) throws Exception {
        return api("POST", project.path() + "/tasks", Map.of("taskNo", no, "name", "交付任务"), admin, 200).path("id").asText();
    }

    private String hardwareAndModel() {
        jdbc.sql("INSERT INTO t_product(product_no,name,status,create_time,update_time) "
                + "VALUES ('MERGE-HW','合并硬件','ACTIVE',UTC_TIMESTAMP(3),UTC_TIMESTAMP(3))").update();
        jdbc.sql("""
                INSERT INTO t_device_model(product_id,name,model_no,status,create_time,update_time)
                SELECT id,'合并设备型号','MERGE-MODEL','UNRELEASED',UTC_TIMESTAMP(3),UTC_TIMESTAMP(3)
                FROM t_product WHERE product_no='MERGE-HW'
                """).update();
        return value("SELECT id FROM t_device_model WHERE model_no='MERGE-MODEL'");
    }

    private String addIssue(String no, String integration, String rd, String hardware, String software, String model, LocalDate date) {
        jdbc.sql("""
                INSERT INTO t_issue(issue_no,title,type,status,proposed_on,proposed_by,problem_html,integration_project_id,
                                    rd_project_id,product_id,software_product_id,device_model_id,create_time,update_time)
                VALUES(:no,:no,'REQUIREMENT','UNASSIGNED',:day,:actor,'<p>隔离验收</p>',:integration,:rd,:hardware,
                       :software,:model,UTC_TIMESTAMP(3),UTC_TIMESTAMP(3))
                """).param("no", no).param("day", date).param("actor", readerId).param("integration", integration)
                .param("rd", rd).param("hardware", hardware).param("software", software).param("model", model).update();
        return jdbc.sql("SELECT id FROM t_issue WHERE issue_no=:no").param("no", no).query(String.class).single();
    }

    private ProjectRef project(String name, String aliases) throws Exception {
        var result = api("POST", PROJECTS, Map.of("name", name, "oaCustomerNames", aliases, "projectType", "LIBRARY",
                "customerTypeItemId", categoryId, "address", PRIVATE_ADDRESS), admin, 200);
        return new ProjectRef(result.path("id").textValue(), result.path("projectNo").textValue(), result.path("version").textValue());
    }

    private static String preview(ProjectRef a, ProjectRef b) {
        return PROJECTS + "/merge-preview?ids=" + a.id() + "&ids=" + b.id();
    }

    private JsonNode merge(ProjectRef target, List<ProjectRef> projects, String token, int status) throws Exception {
        List<Map<String, String>> items = projects.stream().map(row -> Map.of("id", row.id(), "version", row.version())).toList();
        return api("POST", PROJECTS + "/merge", Map.of("targetProjectId", target.id(), "items", items), token, status);
    }

    private static String longAliases(String prefix) {
        return IntStream.range(0, 60).mapToObj(n -> prefix + n + "名称".repeat(54)).collect(Collectors.joining("|"));
    }

    private static void assertError(JsonNode result, String code, String field) {
        assertThat(result.path("errorCode").asText()).isEqualTo(code);
        if (field != null) assertThat(result.path("fieldErrors").path(field).asText()).isNotEmpty();
    }

    private String upload(String purpose, String content, String token) throws Exception {
        String boundary = "prdmanage-merge-test-boundary";
        String body = "--" + boundary + "\r\nContent-Disposition: form-data; name=\"uploadPurpose\"\r\n\r\n" + purpose
                + "\r\n--" + boundary + "\r\nContent-Disposition: form-data; name=\"file\"; filename=\"sample.txt\"\r\n"
                + "Content-Type: text/plain\r\n\r\n" + content + "\r\n--" + boundary + "--\r\n";
        var request = request("/files/uploads", token).header("Content-Type", "multipart/form-data; boundary=" + boundary)
                .POST(HttpRequest.BodyPublishers.ofString(body)).build();
        return read(http.send(request, HttpResponse.BodyHandlers.ofString()), 200).path("fileId").asText();
    }

    private void assertDownload(String path, String contents) throws Exception {
        var response = http.send(request(path, reader).GET().build(), HttpResponse.BodyHandlers.ofString());
        assertThat(response.statusCode()).as(path).isEqualTo(200);
        assertThat(response.body()).isEqualTo(contents);
    }

    private String makeUser(String number, boolean administrator, String hash) {
        jdbc.sql("""
                INSERT INTO t_user(user_no,display_name,department_id,password_hash,status,is_system_admin,create_time,update_time)
                SELECT :number,:number,id,:hash,'ACTIVE',:admin,UTC_TIMESTAMP(3),UTC_TIMESTAMP(3)
                FROM t_department WHERE dept_no='ROOT'
                """).param("number", number).param("hash", hash).param("admin", administrator).update();
        return jdbc.sql("SELECT id FROM t_user WHERE user_no=:number").param("number", number).query(String.class).single();
    }

    private String login(String number) throws Exception {
        return api("POST", "/auth/login", Map.of("userNo", number, "password", password), null, 200)
                .path("accessToken").asText();
    }

    private String value(String sql) {
        return jdbc.sql(sql).query(String.class).single();
    }

    private JsonNode api(String method, String path, Object data, String token, int status) throws Exception {
        var body = data == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofByteArray(json.writeValueAsBytes(data));
        var request = request(path, token).header("Content-Type", "application/json").method(method, body).build();
        return read(http.send(request, HttpResponse.BodyHandlers.ofString()), status);
    }

    private HttpRequest.Builder request(String path, String token) {
        var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/api" + path)).timeout(Duration.ofSeconds(10));
        if (token != null) request.header("Authorization", "Bearer " + token);
        return request;
    }

    private JsonNode read(HttpResponse<String> response, int status) throws IOException {
        var result = json.readTree(response.body());
        assertThat(response.statusCode()).as(response.uri().getPath() + " " + result.path("message").asText()).isEqualTo(status);
        return result.path("data");
    }

    @TestConfiguration
    static class ClockConfiguration {
        @Bean @Primary BusinessClock mergeClock() {
            return new BusinessClock() {
                @Override public Instant now() { return DAY.atTime(0, 5).atZone(BUSINESS_ZONE).toInstant(); }
            };
        }

        @Bean @Primary TestScope mergeScope() {
            return new TestScope();
        }
    }

    static class TestScope implements ObjectScopePolicy {
        volatile long readerId;
        volatile long hiddenTarget;
        volatile long hiddenIssue;

        @Override public boolean mayRead(CurrentUser actor, ObjectKey object) {
            return actor != null && (actor.id() != readerId || hiddenId(object.targetType()) != object.targetId());
        }

        @Override public SqlScope scope(CurrentUser actor, TargetType type, String alias) {
            if (actor == null) return new SqlScope("1=0", Map.of());
            long hidden = hiddenId(type);
            if (actor.id() != readerId || hidden == 0) return new SqlScope("1=1", Map.of());
            return new SqlScope(alias + ".id<>:hidden", Map.of("hidden", hidden));
        }

        private long hiddenId(TargetType type) {
            return switch (type) {
                case ISSUE -> hiddenIssue;
                case INTEGRATION_PROJECT -> hiddenTarget;
                default -> 0;
            };
        }
    }

    private record ProjectRef(String id, String no, String version) {
        String path() { return PROJECTS + "/" + id; }
    }

    private record Linked(String issue, String secondIssue, String retainedTask, String movedTask, String device, String contact) {}
    private record ThreadRef(String root, String reply, String grandchild, String file, JsonNode rootMessage,
                             JsonNode replyMessage, JsonNode grandchildMessage) {}
    private record DocumentRef(String id, String previous, String current) {}
    private record RankingTarget(String id, String ranking, String issueFilter) {}
    private record RankingWindow(String sort, String countKey, LocalDate from, int expected) {}
}
