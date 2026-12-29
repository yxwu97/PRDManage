package com.prdmanage.module.database;

import static com.prdmanage.module.system.role.RoleTypes.BUILTIN_ROLES;
import static com.prdmanage.module.system.role.RoleTypes.RD_ENGINEER;
import static com.prdmanage.module.system.role.RoleTypes.SYS_ADMIN;
import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.prdmanage.module.system.permission.PermissionCatalog;
import com.prdmanage.module.system.role.RoleService;
import com.prdmanage.module.system.role.RoleTypes.RoleMembers;
import com.prdmanage.module.system.role.RoleTypes.RoleOption;
import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.LongStream;
import java.util.stream.Stream;
import java.util.stream.StreamSupport;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

@EnabledIfEnvironmentVariable(named = "PRD_DATABASE_VIEWER_IT", matches = "true")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@DirtiesContext
class DatabaseViewerIntegrationTest {
    private static final String SCHEMA = "prdmanage_dbviewer_it";
    private static final long ISSUE = 9_007_199_254_741_101L;
    private static final long PROJECT = 8_780_210L;
    private static final long ADMIN = 8_780_100L;
    private static final int SAMPLE_COUNT = 12;
    private static final String SPECIAL_TITLE = "数据库验收 !%_' 文本";
    private static final String ADJUSTMENT = "PERFORMANCE_ADJUSTMENT";
    private static final String MASK = "[已屏蔽]";
    private static final String API = "/api/system/database/";

    @Autowired JdbcTemplate jdbc;
    @Autowired ObjectMapper json;
    @Autowired RoleService roles;
    @Autowired PlatformTransactionManager transactions;
    @LocalServerPort int port;

    private final HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build();
    private static Path files;
    private String adminToken;
    private String readerToken;
    private String passwordHash;
    private boolean fixtureStarted;

    @DynamicPropertySource
    static void isolation(DynamicPropertyRegistry registry) throws IOException {
        assertThat(System.getenv("PRD_DB_NAME")).as("独立验收库名").isEqualTo(SCHEMA);
        int mysql = isolatedPort("PRD_DB_PORT", 13327, 3306);
        int redis = isolatedPort("PRD_REDIS_PORT", 16327, 6379);
        files = Files.createTempDirectory("prd-dbviewer-http-it-").toRealPath();
        files.toFile().deleteOnExit();
        registry.add("spring.datasource.url", () -> "jdbc:mysql://127.0.0.1:" + mysql + "/" + SCHEMA
                + "?connectionTimeZone=UTC&forceConnectionTimeZoneToSession=true");
        registry.add("spring.data.redis.host", () -> "127.0.0.1");
        registry.add("spring.data.redis.port", () -> redis);
        String prefix = "dbviewer-it-" + UUID.randomUUID() + ":";
        registry.add("prdmanage.redis-prefix", () -> prefix);
        registry.add("prdmanage.files.root", files::toString);
        registry.add("prdmanage.files.cleanup-interval", () -> "PT24H");
    }

    private static int isolatedPort(String name, int workspacePort, int defaultPort) {
        String value = System.getenv(name);
        assertThat(value).as(name + " 须显式使用隔离端口").matches("[1-9][0-9]{0,4}");
        int port = Integer.parseInt(value);
        assertThat(port).isBetween(1024, 65535).isNotIn(workspacePort, defaultPort);
        return port;
    }

    @BeforeAll
    void prepare() throws Exception {
        assertThat(jdbc.queryForObject("SELECT DATABASE()", String.class)).isEqualTo(SCHEMA);
        assertThat(jdbc.queryForObject("SELECT VERSION()", String.class)).startsWith("8.0.");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM t_issue", Integer.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM t_rd_project_member", Integer.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM t_user WHERE id BETWEEN ? AND ?", Integer.class,
                ADMIN, ADMIN + SAMPLE_COUNT - 1)).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM t_rd_project WHERE id IN (?, ?)", Integer.class,
                PROJECT, PROJECT + 1)).isZero();
        fixtureStarted = true;
        String password = UUID.randomUUID().toString();
        passwordHash = new BCryptPasswordEncoder().encode(password);
        seedRows();
        adminToken = login("viewer-http-it-0", password);
        readerToken = login("viewer-http-it-1", password);
    }

    @AfterAll
    void clean() throws IOException {
        try {
            if (!fixtureStarted) return;
            jdbc.update("DELETE FROM t_document_request WHERE actor_id = ?", ADMIN);
            jdbc.update("DELETE FROM t_user_activation WHERE user_id = ?", ADMIN);
            jdbc.update("DELETE FROM t_operation_log WHERE actor_id BETWEEN ? AND ?",
                    ADMIN, ADMIN + SAMPLE_COUNT - 1);
            jdbc.update("DELETE FROM t_issue WHERE id BETWEEN ? AND ?", ISSUE, ISSUE + SAMPLE_COUNT - 1);
            jdbc.update("DELETE FROM t_rd_project_member WHERE project_id IN (?, ?)", PROJECT, PROJECT + 1);
            jdbc.update("DELETE FROM t_rd_project WHERE id IN (?, ?)", PROJECT, PROJECT + 1);
            jdbc.update("DELETE FROM t_user WHERE id BETWEEN ? AND ?", ADMIN, ADMIN + SAMPLE_COUNT - 1);
        } finally {
            if (files != null) Files.deleteIfExists(files);
        }
    }

    @Test
    void roleSeedsMatchTheRuntimeCatalog() {
        assertThat(jdbc.queryForList("""
                SELECT role_code FROM t_role WHERE role_source='BUILTIN' AND status='ACTIVE' ORDER BY sort_order,id
                """, String.class)).containsExactlyElementsOf(BUILTIN_ROLES);
        for (String role : BUILTIN_ROLES) {
            var actual = jdbc.queryForList("""
                    SELECT CONCAT(p.module_code, ':', p.permission_kind, ':', p.permission_code)
                    FROM t_role_permission p JOIN t_role r ON r.id=p.role_id WHERE r.role_code=?
                    """, String.class, role);
            var scopes = jdbc.queryForList("""
                    SELECT CONCAT(s.module_code, ':', s.scope_code) FROM t_role_data_scope s
                    JOIN t_role r ON r.id=s.role_id WHERE r.role_code=?
                    """, String.class, role);
            var modules = PermissionCatalog.modules().stream()
                    .filter(module -> role.equals(SYS_ADMIN) || !module.code().equals("COCKPIT"))
                    .filter(module -> role.equals(SYS_ADMIN) || role.equals(RD_ENGINEER)
                            || !(module.code().equals("PERFORMANCE") || module.code().equals(ADJUSTMENT)))
                    .toList();
            assertThat(actual).containsExactlyInAnyOrderElementsOf(modules.stream().flatMap(module -> Stream.concat(
                    Stream.of(module.code() + ":MENU:VISIBLE"),
                    seedActions(role, module.code(), module.actions()).stream()
                            .map(action -> module.code() + ":ACTION:" + action))).toList());
            assertThat(scopes).containsExactlyInAnyOrderElementsOf(modules.stream()
                    .map(module -> module.code() + ":" + module.scopes().getFirst()).toList());
        }
    }

    private static List<String> seedActions(String role, String module, List<String> actions) {
        return role.equals(RD_ENGINEER) && module.equals(ADJUSTMENT) ? List.of("VIEW") : actions;
    }

    @Test
    void departmentSeedsAreActiveTopLevelDepartmentsWithCollaboratorAccess() {
        assertThat(jdbc.queryForList("""
                SELECT CONCAT(d.dept_no,'=',d.name) FROM t_department d
                JOIN t_department_role dr ON dr.department_id=d.id JOIN t_role r ON r.id=dr.role_id
                WHERE d.dept_no IN ('ROOT','OPS','SALES','PROCUREMENT','SUPPORT','FEIYUE')
                    AND d.parent_id IS NULL AND d.status='ACTIVE' AND r.role_code='COLLABORATOR'
                ORDER BY d.sort_order,d.id
                """, String.class)).containsExactly("ROOT=研发部", "OPS=运维部", "SALES=销售部",
                "PROCUREMENT=采购部", "SUPPORT=支撑部", "FEIYUE=飞阅公司");
    }

    @Test
    void administratorRoleAssignmentSynchronizesFlagAndInvalidatesPreviousSessions() {
        new TransactionTemplate(transactions).executeWithoutResult(transaction -> {
            transaction.setRollbackOnly();
            long id = roles.options().stream().filter(role -> role.roleCode().equals("SYS_ADMIN"))
                    .mapToLong(RoleOption::id).findFirst().orElseThrow();
            var initial = roles.members(id);
            long user = ADMIN + 1;
            long epoch = jdbc.queryForObject("SELECT session_epoch FROM t_user WHERE id=?", Long.class, user);
            var updatedUsers = Stream.concat(initial.userIds().stream(), Stream.of(user)).toList();
            var assigned = roles.saveMembers(id, new RoleMembers(initial.version(), List.of(), updatedUsers), ADMIN);
            assertThat(jdbc.queryForObject("SELECT is_system_admin FROM t_user WHERE id=?", Boolean.class, user)).isTrue();
            assertThat(roles.userDirectRoles(user)).extracting(RoleOption::roleCode).contains("SYS_ADMIN");
            roles.saveMembers(id, new RoleMembers(assigned.version(), List.of(), initial.userIds()), ADMIN);
            assertThat(jdbc.queryForObject("SELECT is_system_admin FROM t_user WHERE id=?", Boolean.class, user)).isFalse();
            assertThat(jdbc.queryForObject("SELECT session_epoch FROM t_user WHERE id=?", Long.class, user))
                    .isEqualTo(epoch + 2);
        });
    }

    @Test
    void requiresAdministratorOnEveryEndpoint() throws Exception {
        for (String path : List.of("tables", "tables/t_issue/schema", "tables/t_issue/rows", "status")) {
            assertThat(get(path, null, 401).path("errorCode").asText()).isEqualTo("UNAUTHENTICATED");
            assertThat(get(path, readerToken, 403).path("errorCode").asText()).isEqualTo("OPERATION_FORBIDDEN");
            assertThat(get(path, adminToken, 200).isObject()).isTrue();
        }
    }

    @Test
    void coversAllTablesAndColumnsWithChineseDescriptions() throws Exception {
        var tables = get("tables", adminToken, 200);
        assertThat(tables.path("databaseName").asText()).isEqualTo(SCHEMA);
        assertThat(tables.path("tableCount").asInt()).isEqualTo(jdbc.queryForObject(
                "SELECT COUNT(*) FROM information_schema.TABLES WHERE TABLE_SCHEMA = DATABASE()", Integer.class));
        assertThat(tables.path("modules").size()).isEqualTo(10);
        assertThat(named(tables.path("items"), "tableName", "flyway_schema_history")).isNotNull();
        int covered = 0;
        for (var table : tables.path("items")) {
            var name = table.path("tableName").asText();
            assertChinese(table.path("description").asText(), name);
            var schema = get("tables/" + name + "/schema", adminToken, 200);
            for (var column : schema.path("columns")) {
                assertChinese(column.path("description").asText(), name + "." + column.path("columnName").asText());
                covered++;
            }
        }
        assertThat(covered).isEqualTo(jdbc.queryForObject(
                "SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE()", Integer.class));
        var presales = get("tables?module=" + encode("售前技术支持"), adminToken, 200);
        assertThat(presales.path("items").size()).isEqualTo(8);
        assertThat(get("tables?q=" + encode("售前技术支持单"), adminToken, 200).path("items").size())
                .isPositive();
        assertRdImportSchema();
        System.out.printf("V02 dictionary: %d tables, %d columns, %d Chinese modules.%n",
                tables.path("tableCount").asInt(), covered, tables.path("modules").size());
    }

    @Test
    void expectedDateMetadataIsDocumentedAndHistoricalDatesCannotBeUsedForSorting() throws Exception {
        for (var entry : Map.of("t_presales_support", "legacy_expected_completion_date",
                "t_review_cutover", "expected_from_month", "t_review_oa_fact", "expected_state").entrySet()) {
            String path = "tables/" + entry.getKey() + "/schema";
            var columns = get(path, adminToken, 200).path("columns");
            assertThat(named(columns, "columnName", entry.getValue()).path("description").asText()).contains("预计");
            get(path, readerToken, 403);
        }
        assertValidation("tables/t_presales_support/rows?sortBy=legacy_expected_completion_date", "sortBy");
    }

    private void assertRdImportSchema() throws Exception {
        var tasks = get("tables/t_rd_task/schema", adminToken, 200).path("columns");
        assertThat(named(tasks, "columnName", "predecessor_task_ids").path("description").asText()).contains("前置");
        assertThat(named(tasks, "columnName", "sort_order").path("description").asText()).contains("顺序");
        var run = get("tables/t_rd_project_import_run/schema", adminToken, 200).path("columns");
        var failure = get("tables/t_rd_project_import_failure/schema", adminToken, 200).path("columns");
        assertThat(named(run, "columnName", "started_by").path("foreignKeyTarget").asText()).isEqualTo("t_user.id");
        assertThat(named(failure, "columnName", "run_id").path("foreignKeyTarget").asText())
                .isEqualTo("t_rd_project_import_run.id");
    }

    @Test
    void returnsThePerformanceAdjustmentDictionaryAndConstraints() throws Exception {
        var schema = get("tables/t_performance_adjustment/schema", adminToken, 200);
        var columns = schema.path("columns");
        assertThat(columns).hasSize(13);
        for (var column : columns) {
            assertChinese(column.path("description").asText(), column.path("columnName").asText());
        }
        assertPhysical(columns, "assessment_month", "ascii", "ascii_bin", "");
        assertPhysical(columns, "module_type", "ascii", "ascii_bin", "");
        assertThat(named(columns, "columnName", "business_key").path("description").asText())
                .isEqualTo("关联业务唯一键，其他类固定为 0");
        for (String column : List.of("user_id", "adjusted_by")) {
            assertThat(named(columns, "columnName", column).path("foreignKeyTarget").asText()).isEqualTo("t_user.id");
        }
        var constraints = schema.path("constraints");
        assertThat(stream(constraints).filter(item -> item.path("constraintType").asText().equals("CHECK"))
                .map(item -> item.path("constraintName").asText()))
                .containsExactlyInAnyOrder("ck_perf_adj_month", "ck_perf_adj_module", "ck_perf_adj_business",
                        "ck_perf_adj_score");
        assertThat(stream(constraints).filter(item -> item.path("constraintType").asText().equals("FOREIGN KEY"))
                .map(item -> item.path("constraintName").asText()))
                .containsExactlyInAnyOrder("fk_perf_adj_user", "fk_perf_adj_adjuster");
        assertThat(named(constraints, "constraintName", "uq_perf_adj_four_tuple").path("constraintType").asText())
                .isEqualTo("UNIQUE");
        assertThat(texts(schema.path("indexes"), "indexName")).containsExactlyInAnyOrder(
                "PRIMARY", "ix_perf_adj_month_user", "ix_perf_adj_user_month", "ix_perf_adj_adjuster",
                "ix_perf_adj_module_biz", "uq_perf_adj_four_tuple");
        var unique = named(schema.path("indexes"), "indexName", "uq_perf_adj_four_tuple");
        assertThat(unique.path("nonUnique").booleanValue()).isFalse();
        assertThat(texts(unique.path("columns"), "columnName"))
                .containsExactly("assessment_month", "module_type", "user_id", "business_key");
    }

    @Test
    void returnsTheAdjustmentAttachmentRelationship() throws Exception {
        var schema = get("tables/t_performance_adjustment_attachment/schema", adminToken, 200);
        var columns = schema.path("columns");
        assertThat(columns).hasSize(3);
        assertThat(named(columns, "columnName", "adjustment_id").path("foreignKeyTarget").asText())
                .isEqualTo("t_performance_adjustment.id");
        assertThat(named(columns, "columnName", "file_id").path("foreignKeyTarget").asText())
                .isEqualTo("t_file.id");
        var unique = named(schema.path("indexes"), "indexName", "uq_perf_adj_attachment_file");
        assertThat(unique.path("nonUnique").asBoolean()).isFalse();
        assertThat(texts(unique.path("columns"), "columnName")).containsExactly("file_id");
    }

    @Test
    void returnsPhysicalDefinitionsAndConstraints() throws Exception {
        var issue = get("tables/t_issue/schema", adminToken, 200);
        var columns = issue.path("columns");
        assertPhysical(columns, "status", "ascii", "ascii_bin", "");
        assertPhysical(columns, "issue_no", "utf8mb4", "utf8mb4_bin", "");
        assertPhysical(columns, "id", null, null, "auto_increment");
        assertPhysical(columns, "create_time", null, null, "");
        assertThat(named(columns, "columnName", "proposed_by").path("foreignKeyTarget").asText())
                .isEqualTo("t_user.id");
        assertThat(named(columns, "columnName", "expected_completion_date").path("description").asText())
                .contains("预计完成");
        var expected = named(issue.path("indexes"), "indexName", "idx_issue_expected_completion");
        assertThat(texts(expected.path("columns"), "columnName"))
                .containsExactly("status", "expected_completion_date", "id");
        var presales = get("tables/t_presales_support/schema", adminToken, 200);
        assertPhysical(presales.path("columns"), "support_no", "utf8mb4", "utf8mb4_bin", "");
        assertThat(named(presales.path("columns"), "columnName", "expected_completion_date")
                .path("description").asText()).contains("预计完成");
        var presalesExpected = named(presales.path("indexes"), "indexName", "ix_presales_expected_completion");
        assertThat(texts(presalesExpected.path("columns"), "columnName"))
                .containsExactly("status", "expected_completion_date", "id");
        var member = get("tables/t_rd_project_member/schema", adminToken, 200);
        assertThat(stream(member.path("primaryKeyColumns")).map(JsonNode::asText).toList())
                .containsExactly("project_id", "user_id");
        var document = get("tables/t_document/schema", adminToken, 200);
        var check = named(document.path("constraints"), "constraintName", "ck_document_object");
        assertThat(check.path("constraintType").asText()).isEqualTo("CHECK");
        assertThat(check.path("detail").asText()).contains("target_type", "target_id");
    }

    @Test
    void usesPrimaryKeyTieBreakersForBothPagesInEitherDirection() throws Exception {
        for (String direction : List.of("ASC", "DESC")) {
            String issue = "tables/t_issue/rows?sortBy=status&sortDir=" + direction;
            var ids = Stream.concat(values(get(issue, adminToken, 200)), values(get(issue + "&pageNum=2", adminToken, 200)))
                    .map(row -> row.path("id").textValue()).toList();
            assertThat(ids).containsExactlyElementsOf(LongStream.range(ISSUE, ISSUE + SAMPLE_COUNT)
                    .mapToObj(Long::toString).toList());
            String member = "tables/t_rd_project_member/rows?sortBy=responsibility&sortDir=" + direction;
            var tuples = Stream.concat(values(get(member, adminToken, 200)),
                            values(get(member + "&pageNum=2", adminToken, 200)))
                    .map(row -> row.path("project_id").textValue() + "/" + row.path("user_id").textValue()).toList();
            assertThat(tuples).containsExactlyElementsOf(LongStream.range(0, SAMPLE_COUNT)
                    .mapToObj(n -> (PROJECT + n / 6) + "/" + (ADMIN + n)).toList());
        }
        assertThat(get("tables/t_issue/rows", adminToken, 200).path("pageSize").asInt()).isEqualTo(10);
        for (int size : new int[] {20, 50, 100}) {
            var page = get("tables/t_issue/rows?pageSize=" + size, adminToken, 200);
            assertThat(page.path("items").size()).isEqualTo(SAMPLE_COUNT);
        }
        assertThat(values(get("tables/t_number_sequence/rows", adminToken, 200)).findFirst().orElseThrow()
                .path("sequence_key").textValue()).isNotBlank();
    }

    @Test
    void appliesTypedFiltersAndTreatsSpecialCharactersLiterally() throws Exception {
        assertThat(filterCount("title", "CONTAINS", "!%_'")).isOne();
        assertThat(filterCount("title", "EQ", SPECIAL_TITLE)).isOne();
        assertThat(filterCount("id", "EQ", Long.toString(ISSUE))).isOne();
        assertThat(filterCount("id", "CONTAINS", Long.toString(ISSUE))).isOne();
        assertThat(filterCount("proposed_on", "EQ", "2026-11-29")).isEqualTo(SAMPLE_COUNT);
        assertThat(filterCount("proposed_on", "CONTAINS", "2026-11")).isEqualTo(SAMPLE_COUNT);
        assertThat(filterCount("expected_completion_date", "IS_NULL", null)).isEqualTo(SAMPLE_COUNT - 1);
        assertThat(filterCount("expected_completion_date", "IS_NOT_NULL", null)).isOne();
        assertThat(values(get("tables/t_user/rows?filterColumn=is_system_admin&filterOp=EQ&filterValue=true",
                adminToken, 200)).allMatch(row -> row.path("is_system_admin").isBoolean()
                        && row.path("is_system_admin").booleanValue())).isTrue();
        assertValidation("tables/t_issue/rows?filterColumn=id&filterOp=EQ&filterValue=abc", "filterValue");
        assertValidation("tables/t_issue/rows?filterColumn=proposed_on&filterOp=EQ&filterValue=2026-02-30", "filterValue");
        assertValidation("tables/t_issue/rows?filterColumn=id&filterOp=MATCH", "filterOp");
        assertValidation("tables/t_issue/rows?sortBy=id&sortDir=DOWN", "sortDir");
        assertValidation("tables/t_issue/rows?pageSize=11", "pageSize");
    }

    @Test
    void masksCredentialsBeforeProjectionAndRejectsUnknownIdentifiers() throws Exception {
        var users = get("tables/t_user/rows?filterColumn=user_no&filterOp=EQ&filterValue=viewer-http-it-0", adminToken, 200);
        assertThat(values(users).findFirst().orElseThrow().path("password_hash").textValue()).isEqualTo(MASK);
        assertThat(users.toString().contains(passwordHash)).as("不传输密码哈希").isFalse();
        var activations = get("tables/t_user_activation/rows?filterColumn=user_id&filterOp=EQ&filterValue=" + ADMIN,
                adminToken, 200);
        assertThat(values(activations).findFirst().orElseThrow().path("token_digest").textValue()).isEqualTo(MASK);
        assertThat(activations.toString().contains("ba".repeat(32))).as("不传输激活摘要").isFalse();
        var requests = get("tables/t_document_request/rows?filterColumn=actor_id&filterOp=EQ&filterValue=" + ADMIN,
                adminToken, 200);
        assertThat(values(requests).findFirst().orElseThrow().path("request_digest").asText())
                .startsWith("0x" + "ff".repeat(32)).contains("32 字节");
        assertValidation("tables/t_user/rows?sortBy=password_hash", "sortBy");
        assertValidation("tables/t_user_activation/rows?filterColumn=token_digest&filterOp=IS_NOT_NULL", "filterColumn");
        assertValidation("tables/t_issue/rows?sortBy=" + encode("title`; --"), "sortBy");
        assertValidation("tables/t_issue/rows?filterColumn=TITLE&filterOp=IS_NOT_NULL", "filterColumn");
        assertThat(get("tables/T_ISSUE/schema", adminToken, 404).path("errorCode").asText())
                .isEqualTo("RESOURCE_NOT_FOUND");
        assertThat(get("tables/not_a_real_table/rows", adminToken, 404).path("errorCode").asText())
                .isEqualTo("RESOURCE_NOT_FOUND");
    }

    @Test
    void preservesPrecisionAndTruncatesTextAndJsonInSql() throws Exception {
        var page = get("tables/t_issue/rows", adminToken, 200);
        var row = page.path("items").get(0);
        assertThat(page.path("total").textValue()).isEqualTo(Integer.toString(SAMPLE_COUNT));
        assertThat(row.path("values").path("id").textValue()).isEqualTo(Long.toString(ISSUE));
        assertThat(row.path("values").path("proposed_on").textValue()).isEqualTo("2026-11-29");
        assertThat(Instant.parse(row.path("values").path("create_time").textValue())).isNotNull();
        assertThat(row.path("values").path("problem_html").textValue()).hasSize(4000);
        assertThat(row.path("truncatedColumns").path("problem_html").asInt()).isEqualTo(4101);
        var audit = get("tables/t_operation_log/rows?filterColumn=action&filterOp=EQ&filterValue=VIEWER_IT",
                adminToken, 200);
        assertThat(values(audit).findFirst().orElseThrow().path("change_summary").textValue()).hasSize(4000);
        assertThat(audit.path("items").get(0).path("truncatedColumns").path("change_summary").asInt())
                .isGreaterThan(4000);
    }

    @Test
    void collectsRuntimeMetricsOnMysql80() throws Exception {
        var snapshot = get("status", adminToken, 200);
        var connections = snapshot.path("connections");
        var innodb = snapshot.path("innodb");
        assertThat(snapshot.path("mysqlVersion").asText()).startsWith("8.0.");
        assertThat(Instant.parse(snapshot.path("capturedAt").asText())).isNotNull();
        assertThat(snapshot.path("uptimeSeconds").isTextual()).isTrue();
        assertThat(snapshot.path("connectionPool").path("available").asBoolean()).isTrue();
        assertThat(snapshot.path("workload").path("slowQueries").isTextual()).isTrue();
        assertThat(connections.path("abortedConnects").isTextual()).isTrue();
        assertThat(connections.path("abortedClients").isTextual()).isTrue();
        assertThat(connections.path("usagePercent").isNumber()).isTrue();
        assertThat(innodb.path("usagePercent").isNumber()).isTrue();
        assertThat(innodb.path("hitRatioPercent").isNumber()).isTrue();
        assertThat(snapshot.path("storageSummary").path("tableCount").asInt()).isEqualTo(jdbc.queryForObject(
                "SELECT COUNT(*) FROM information_schema.TABLES WHERE TABLE_SCHEMA = DATABASE()", Integer.class));
        System.out.printf("MySQL %s status captured at %s: 60 tables, Hikari available, connections %s/%s, "
                        + "aborted %s/%s, buffer usage %s%%, hit %s%%%n",
                snapshot.path("mysqlVersion").asText(), snapshot.path("capturedAt").asText(),
                connections.path("threadsConnected").asText(), connections.path("maxConnections").asText(),
                connections.path("abortedConnects").asText(), connections.path("abortedClients").asText(),
                innodb.path("usagePercent").asText(), innodb.path("hitRatioPercent").asText());
    }

    private long filterCount(String column, String operation, String value) throws Exception {
        String suffix = value == null ? "" : "&filterValue=" + encode(value);
        return get("tables/t_issue/rows?filterColumn=" + column + "&filterOp=" + operation + suffix, adminToken, 200)
                .path("total").asLong();
    }

    private void assertValidation(String query, String field) throws Exception {
        var invalid = get(query, adminToken, 422);
        assertThat(invalid.path("errorCode").asText()).isEqualTo("VALIDATION_FAILED");
        assertThat(invalid.path("fieldErrors").path(field).textValue()).isNotBlank();
    }

    private static void assertPhysical(JsonNode columns, String name, String charset, String collation, String extra) {
        var column = named(columns, "columnName", name);
        assertThat(column.path("characterSetName").textValue()).as(name + " charset").isEqualTo(charset);
        assertThat(column.path("collationName").textValue()).as(name + " collation").isEqualTo(collation);
        assertThat(column.path("extra").textValue()).as(name + " extra").isEqualTo(extra);
    }

    private static void assertChinese(String text, String name) {
        assertThat(text).as(name).isNotBlank().containsPattern("\\p{IsHan}");
    }

    private static JsonNode named(JsonNode rows, String field, String value) {
        return stream(rows).filter(row -> row.path(field).asText().equals(value)).findFirst()
                .orElseThrow(() -> new AssertionError("缺少 " + field + "=" + value));
    }

    private static List<String> texts(JsonNode rows, String field) {
        return stream(rows).map(row -> row.path(field).textValue()).toList();
    }

    private static Stream<JsonNode> values(JsonNode page) {
        return stream(page.path("items")).map(row -> row.path("values"));
    }

    private static Stream<JsonNode> stream(JsonNode array) {
        return StreamSupport.stream(array.spliterator(), false);
    }

    private JsonNode get(String path, String token, int status) throws Exception {
        var request = request(API + path);
        if (token != null) request.header("Authorization", "Bearer " + token);
        return send(request.GET().build(), status);
    }

    private String login(String userNo, String password) throws Exception {
        var payload = json.writeValueAsBytes(Map.of("userNo", userNo, "password", password));
        var login = request("/api/auth/login").header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofByteArray(payload)).build();
        return send(login, 200).path("accessToken").textValue();
    }

    private HttpRequest.Builder request(String path) {
        return HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
                .timeout(Duration.ofSeconds(15));
    }

    private JsonNode send(HttpRequest request, int expected) throws Exception {
        var response = client.send(request, HttpResponse.BodyHandlers.ofByteArray());
        var body = json.readTree(response.body());
        assertThat(response.statusCode()).as(request.uri().getPath() + " " + body.path("message").asText())
                .isEqualTo(expected);
        return body.path("data");
    }

    private static String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }

    private void seedRows() {
        for (long project : List.of(PROJECT, PROJECT + 1)) {
            jdbc.update("""
                    INSERT INTO t_rd_project (id, project_no, name, project_type, development_type, project_size,
                                              status, create_time, update_time)
                    VALUES (?, ?, '数据库查看验收项目', 'SOFTWARE', 'ITERATION', 'SMALL', 'IN_PROGRESS',
                            UTC_TIMESTAMP(3), UTC_TIMESTAMP(3))
                    """, project, "VIEWER-IT-" + project);
        }
        long dept = jdbc.queryForObject("SELECT id FROM t_department WHERE dept_no = 'ROOT'", Long.class);
        for (int index = 0; index < SAMPLE_COUNT; index++) seedProjectMemberAndIssue(dept, index);
        jdbc.update("""
                INSERT INTO t_user_activation (user_id, token_digest, expires_at, create_time, update_time)
                VALUES (?, UNHEX(REPEAT('ba', 32)), UTC_TIMESTAMP(3), UTC_TIMESTAMP(3), UTC_TIMESTAMP(3))
                """, ADMIN);
        jdbc.update("""
                INSERT INTO t_document_request (actor_id, client_request_id, request_digest, create_time)
                VALUES (?, 'VIEWER-IT', UNHEX(REPEAT('ff', 32)), UTC_TIMESTAMP(3))
                """, ADMIN);
        jdbc.update("""
                INSERT INTO t_operation_log (actor_id, target_type, target_id, action, change_summary, create_time)
                VALUES (?, 'USER', ?, 'VIEWER_IT', JSON_OBJECT('text', REPEAT('测', 4101)), UTC_TIMESTAMP(3))
                """, ADMIN, ADMIN);
    }

    private void seedProjectMemberAndIssue(long dept, int index) {
        long user = ADMIN + index;
        long project = PROJECT + index / 6;
        jdbc.update("""
                INSERT INTO t_user (id, user_no, display_name, department_id, password_hash, status,
                                    is_system_admin, create_time, update_time)
                VALUES (?, ?, '数据库查看验收用户', ?, ?, 'ACTIVE', ?, UTC_TIMESTAMP(3), UTC_TIMESTAMP(3))
                """, user, "viewer-http-it-" + index, dept, passwordHash, index == 0);
        jdbc.update("""
                INSERT INTO t_rd_project_member (project_id, user_id, responsibility, create_time, update_time)
                VALUES (?, ?, '同组', UTC_TIMESTAMP(3), UTC_TIMESTAMP(3))
                """, project, user);
        jdbc.update("""
                INSERT INTO t_issue (id, issue_no, title, type, status, rd_project_id, proposed_by, proposed_on,
                                     expected_completion_date, problem_html, create_time, update_time)
                VALUES (?, ?, ?, 'BUG', 'UNASSIGNED', ?, ?, '2026-11-29', ?, REPEAT('测', 4101),
                        UTC_TIMESTAMP(3), UTC_TIMESTAMP(3))
                """, ISSUE + index, "VIEWER-IT-" + index, index == 0 ? SPECIAL_TITLE : "数据库验收普通文本",
                project, user, index == 0 ? "2026-12-01" : null);
    }
}
