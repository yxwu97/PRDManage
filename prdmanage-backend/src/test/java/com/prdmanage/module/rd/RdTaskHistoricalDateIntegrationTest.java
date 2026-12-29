package com.prdmanage.module.rd;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.prdmanage.common.CurrentUser;
import com.prdmanage.module.system.permission.PermissionService;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

@SpringBootTest
@AutoConfigureMockMvc
@DirtiesContext
@EnabledIfEnvironmentVariable(named = "PRD_RD_HISTORY_IT", matches = "true")
class RdTaskHistoricalDateIntegrationTest {
    private static final String DB = "prdmanage_rd_history_it";
    private static final String API = "/api/tasks/historical-dates";
    private static final LocalDate DUE = LocalDate.of(2026, 11, 30);
    private static final String ALL = """
            {"scope":"ALL_MATCHING","confirmAll":true}
            """;
    private static Path files;

    @Autowired JdbcTemplate jdbc;
    @Autowired MockMvc mvc;
    @Autowired PermissionService permissions;
    private CurrentUser admin;
    private boolean fixtureStarted;

    @DynamicPropertySource
    static void isolate(DynamicPropertyRegistry props) throws IOException {
        assertThat(System.getenv("PRD_DB_NAME")).isEqualTo(DB);
        int db = isolatedPort("PRD_DB_PORT", 13327, 3306);
        int redis = isolatedPort("PRD_REDIS_PORT", 16327, 6379);
        files = Files.createTempDirectory("prd-rd-history-it-");
        String prefix = "rd-history-it-" + UUID.randomUUID() + ":";
        props.add("spring.datasource.url", () -> "jdbc:mysql://127.0.0.1:" + db + "/" + DB
                + "?connectionTimeZone=UTC&forceConnectionTimeZoneToSession=true");
        props.add("spring.data.redis.host", () -> "127.0.0.1");
        props.add("spring.data.redis.port", () -> redis);
        props.add("prdmanage.redis-prefix", () -> prefix);
        props.add("prdmanage.files.root", files::toString);
        props.add("prdmanage.files.cleanup-interval", () -> "PT24H");
    }

    private static int isolatedPort(String key, int workspace, int defaultPort) {
        String value = System.getenv(key);
        assertThat(value).matches("[1-9][0-9]{0,4}");
        int port = Integer.parseInt(value);
        assertThat(port).isBetween(1024, 65_535).isNotIn(workspace, defaultPort);
        return port;
    }

    @BeforeEach
    void verifyIsolatedFixtures() {
        assertThat(jdbc.queryForObject("SELECT DATABASE()", String.class)).isEqualTo(DB);
        assertThat(count("SELECT COUNT(*) FROM t_rd_project")).isZero();
        assertThat(count("SELECT COUNT(*) FROM t_rd_task")).isZero();
        assertThat(count("SELECT COUNT(*) FROM t_user WHERE NOT is_system_admin")).isZero();
        var id = jdbc.queryForObject("SELECT id FROM t_user WHERE is_system_admin ORDER BY id LIMIT 1", Long.class);
        admin = new CurrentUser(id, "admin", "验收管理员", true);
        fixtureStarted = true;
    }

    @AfterEach
    void cleanFixtures() {
        if (!fixtureStarted) return;
        assertThat(jdbc.queryForObject("SELECT DATABASE()", String.class)).isEqualTo(DB);
        jdbc.update("""
                DELETE l FROM t_operation_log l JOIN t_rd_task t ON t.id=l.target_id
                WHERE l.target_type='RD_TASK' AND l.action='HISTORICAL_DATE'
                """);
        jdbc.update("DELETE FROM t_rd_task_participant");
        jdbc.update("DELETE FROM t_rd_task");
        jdbc.update("UPDATE t_rd_project SET parent_id=NULL WHERE parent_id IS NOT NULL");
        jdbc.update("DELETE FROM t_rd_project");
        jdbc.update("DELETE FROM t_user_role WHERE user_id IN (SELECT id FROM t_user WHERE user_no='history-it')");
        jdbc.update("DELETE FROM t_user WHERE user_no IN ('history-it','history-it-admin')");
    }

    @AfterAll
    static void cleanPrivateRoot() throws IOException {
        if (files == null) return;
        try (var paths = Files.walk(files)) {
            for (var path : paths.sorted(Comparator.reverseOrder()).toList()) Files.deleteIfExists(path);
        }
    }

    @Test
    void previewsReadOnlyProjectsThenFillsSelectedAndAllThroughNormalEndpoints() throws Exception {
        long closed = project("CLOSED", null, "CLOSED", false);
        long archived = project("ARCHIVED", null, "IN_PROGRESS", true);
        long inherited = project("INHERITED", archived, "IN_PROGRESS", false);
        long selected = task(closed, "T-SELECTED", "COMPLETED", DUE, null, " 原任务说明 ");
        long direct = task(archived, "T-DIRECT", "COMPLETED", DUE, null, null);
        long child = task(inherited, "T-CHILD", "COMPLETED", DUE, null, null);
        long noDates = task(closed, "T-EMPTY", "COMPLETED", null, null, null);
        long existing = task(closed, "T-EXISTING", "COMPLETED", DUE, DUE.plusDays(1), null);
        long cancelled = task(closed, "T-CANCELLED", "CANCELLED", DUE, null, null);
        var originalProjects = jdbc.queryForList("SELECT id,status,archived_at,version FROM t_rd_project ORDER BY id");

        mvc.perform(get(API + "/candidates").with(as(admin))).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(3))
                .andExpect(jsonPath("$.data.items[0].id").value(Long.toString(selected)))
                .andExpect(jsonPath("$.data.items[0].version").value("0"))
                .andExpect(jsonPath("$.data.items[0].targetActualEndDate").value(DUE.toString()))
                .andExpect(jsonPath("$.data.items[2].projectNo").value("INHERITED"));
        assertThat(auditCount()).isZero();
        assertThat(actual(selected)).isNull();
        request(admin, selection(item(selected, 0), item(noDates, 0))).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.updatedCount").value(1)).andExpect(jsonPath("$.data.skippedCount").value(1));
        request(admin, "{\"scope\":\"ALL_MATCHING\"}").andExpect(status().isUnprocessableEntity());
        request(admin, ALL).andExpect(status().isOk()).andExpect(jsonPath("$.data.updatedCount").value(2));
        request(admin, ALL).andExpect(status().isOk()).andExpect(jsonPath("$.data.updatedCount").value(0));

        assertThat(actual(selected)).isEqualTo(DUE);
        assertThat(actual(direct)).isEqualTo(DUE);
        assertThat(actual(child)).isEqualTo(DUE);
        assertThat(actual(noDates)).isNull();
        assertThat(actual(existing)).isEqualTo(DUE.plusDays(1));
        assertThat(actual(cancelled)).isNull();
        assertThat(version(selected)).isEqualTo(1);
        assertThat(description(selected)).startsWith(" 原任务说明 \n历史数据更新：实际完成日期由空补为 2026-11-30")
                .contains("来源为预计完成日期", "更新人验收管理员", "更新日期");
        assertThat(auditCount()).isEqualTo(3);
        assertThat(jdbc.queryForList("SELECT id,status,archived_at,version FROM t_rd_project ORDER BY id"))
                .containsExactlyElementsOf(originalProjects);
        assertAuditVisible();
        assertReadOnly(selected, "INVALID_TRANSITION");
        assertReadOnly(direct, "OBJECT_ARCHIVED");
        assertReadOnly(child, "OBJECT_ARCHIVED");
    }

    @Test
    void staleSelectionAndOverlongDescriptionLeaveWholeBatchUnchanged() throws Exception {
        long project = project("OPEN", null, "IN_PROGRESS", false);
        long first = task(project, "T-FIRST", "COMPLETED", DUE, null, "保留说明");
        long changed = task(project, "T-CHANGED", "COMPLETED", DUE, null, null);
        jdbc.update("UPDATE t_rd_task SET planned_end_date=?,version=1 WHERE id=?", DUE.minusDays(1), changed);
        request(admin, selection(item(first, 0), item(changed, 0))).andExpect(status().isConflict())
                .andExpect(jsonPath("$.data.errorCode").value("VERSION_CONFLICT"))
                .andExpect(jsonPath("$.data.conflicts[0]").value("T-CHANGED"));
        assertThat(actual(first)).isNull();
        assertThat(actual(changed)).isNull();
        long longNote = task(project, "T-LONG", "COMPLETED", DUE, null, "汉".repeat(21_845));
        request(admin, selection(item(first, 0), item(longNote, 0))).andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.containsString("T-LONG")));
        assertThat(actual(first)).isNull();
        assertThat(version(first)).isZero();
        assertThat(description(first)).isEqualTo("保留说明");
        assertThat(actual(longNote)).isNull();
        assertThat(auditCount()).isZero();
    }

    @Test
    void concurrentAdministratorsRecordOneUpdateAndOneAuditEntry() throws Exception {
        long project = project("OPEN", null, "IN_PROGRESS", false);
        long id = task(project, "T-ONE", "COMPLETED", DUE, null, null);
        var another = user("history-it-admin", "另一管理员", true);
        var start = new CountDownLatch(1);
        try (var executor = Executors.newFixedThreadPool(2)) {
            var a = executor.submit(() -> concurrentResult(start, admin, id));
            var b = executor.submit(() -> concurrentResult(start, another, id));
            start.countDown();
            assertThat(List.of(a.get(15, TimeUnit.SECONDS), b.get(15, TimeUnit.SECONDS)))
                    .containsExactlyInAnyOrder(200, 409);
        }
        assertThat(actual(id)).isEqualTo(DUE);
        assertThat(version(id)).isEqualTo(1);
        assertThat(auditCount()).isEqualTo(1);
    }

    @Test
    void rejectsNonAdminWithTaskEditPermission() throws Exception {
        var engineer = engineer();
        assertThat(permissions.hasAction(engineer, "RD_TASK", "EDIT")).isTrue();
        mvc.perform(get(API + "/candidates").with(as(engineer))).andExpect(status().isForbidden());
        request(engineer, ALL).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.data.errorCode").value("OPERATION_FORBIDDEN"));
    }

    @Test
    void completedTaskEntersMonthlyAssessmentAfterActualDateIsWritten() throws Exception {
        var engineer = engineer();
        long project = project("OPEN", null, "IN_PROGRESS", false);
        long id = task(project, "T-PERFORMANCE", "COMPLETED", DUE, null, null);
        jdbc.update("UPDATE t_rd_task SET create_time='2026-11-01 00:00:00' WHERE id=?", id);
        jdbc.update("""
                INSERT INTO t_rd_task_participant(task_id,role,user_id,create_time)
                VALUES (?,'OWNER',?,UTC_TIMESTAMP(3))
                """, id, engineer.id());
        assertMonthly(0);
        request(admin, selection(item(id, 0))).andExpect(status().isOk());
        assertMonthly(1);
        mvc.perform(get("/api/performance/analysis").param("month", "2026-11").param("dimension", "TASK")
                        .param("trendUserIds", Long.toString(engineer.id())).with(as(admin)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.trends[0].points[11].month").value("2026-11"))
                .andExpect(jsonPath("$.data.trends[0].points[11].score").value(30.0));
    }

    private void assertMonthly(int completed) throws Exception {
        mvc.perform(get("/api/performance/tasks").param("month", "2026-11").param("q", "history-it").with(as(admin)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.total").value(1))
                .andExpect(jsonPath("$.data.items[0].totalCount").value(completed))
                .andExpect(jsonPath("$.data.items[0].completedCount").value(completed))
                .andExpect(jsonPath("$.data.items[0].overdueCompletedCount").value(0))
                .andExpect(jsonPath("$.data.items[0].finalScore").value(30.0));
    }

    private int concurrentResult(CountDownLatch start, CurrentUser actor, long id) throws Exception {
        if (!start.await(5, TimeUnit.SECONDS)) throw new IllegalStateException("并发验收未启动");
        return request(actor, selection(item(id, 0))).andReturn().getResponse().getStatus();
    }

    private void assertReadOnly(long id, String errorCode) throws Exception {
        mvc.perform(post("/api/tasks/{id}", id).with(as(admin)).contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"尝试编辑\",\"version\":\"1\"}"))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.data.errorCode").value(errorCode));
    }

    private void assertAuditVisible() throws Exception {
        mvc.perform(get("/api/system/security-audit").param("targetType", "RD_TASK")
                        .param("action", "HISTORICAL_DATE").with(as(admin)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.total").value(3))
                .andExpect(jsonPath("$.data.items[0].metadata.actualCompletionDateBefore").value("—"))
                .andExpect(jsonPath("$.data.items[0].metadata.actualCompletionDateAfter").value(DUE.toString()))
                .andExpect(jsonPath("$.data.items[0].metadata.actualDateSource").value("预计完成日期"));
    }

    private ResultActions request(CurrentUser actor, String json) throws Exception {
        return mvc.perform(post(API).with(as(actor)).contentType(MediaType.APPLICATION_JSON).content(json));
    }

    private static RequestPostProcessor as(CurrentUser actor) {
        List<SimpleGrantedAuthority> authorities = actor.systemAdmin()
                ? List.of(new SimpleGrantedAuthority("ROLE_SYSTEM_ADMIN")) : List.of();
        return authentication(UsernamePasswordAuthenticationToken.authenticated(actor, null, authorities));
    }

    private CurrentUser user(String number, String name, boolean systemAdmin) {
        jdbc.update("""
                INSERT INTO t_user(user_no,display_name,department_id,status,is_system_admin,create_time,update_time)
                SELECT ?,?,id,'ACTIVE',?,UTC_TIMESTAMP(3),UTC_TIMESTAMP(3)
                FROM t_department WHERE dept_no='ROOT'
                """, number, name, systemAdmin);
        var id = jdbc.queryForObject("SELECT id FROM t_user WHERE user_no=?", Long.class, number);
        return new CurrentUser(id, number, name, systemAdmin);
    }

    private CurrentUser engineer() {
        var engineer = user("history-it", "验收工程师", false);
        jdbc.update("""
                INSERT INTO t_user_role(user_id,role_id,create_time)
                SELECT ?,id,UTC_TIMESTAMP(3) FROM t_role WHERE role_code='RD_ENGINEER'
                """, engineer.id());
        return engineer;
    }

    private static String selection(String... items) {
        return "{\"scope\":\"SELECTED\",\"items\":[" + String.join(",", items) + "]}";
    }

    private static String item(long id, long version) {
        return "{\"id\":\"%d\",\"version\":\"%d\"}".formatted(id, version);
    }

    private long project(String number, Long parent, String status, boolean archived) {
        jdbc.update("""
                INSERT INTO t_rd_project(project_no,name,parent_id,project_type,development_type,project_size,status,
                                         create_time,update_time,archived_at)
                VALUES (?, ?, ?, 'SOFTWARE', 'ITERATION', 'SMALL', ?, UTC_TIMESTAMP(3), UTC_TIMESTAMP(3),
                        IF(?, UTC_TIMESTAMP(3), NULL))
                """, number, number, parent, status, archived);
        return jdbc.queryForObject("SELECT id FROM t_rd_project WHERE project_no=?", Long.class, number);
    }

    private long task(long project, String number, String status, LocalDate planned, LocalDate actual, String description) {
        jdbc.update("""
                INSERT INTO t_rd_task(project_id,task_no,name,status,planned_end_date,actual_end_date,description,
                                      create_time,update_time)
                VALUES (?, ?, ?, ?, ?, ?, ?, UTC_TIMESTAMP(3), UTC_TIMESTAMP(3))
                """, project, number, number, status, planned, actual, description);
        return jdbc.queryForObject("SELECT id FROM t_rd_task WHERE task_no=?", Long.class, number);
    }

    private int auditCount() {
        return count("SELECT COUNT(*) FROM t_operation_log WHERE target_type='RD_TASK' AND action='HISTORICAL_DATE'");
    }

    private int count(String sql) {
        return jdbc.queryForObject(sql, Integer.class);
    }

    private LocalDate actual(long id) {
        return jdbc.queryForObject("SELECT actual_end_date FROM t_rd_task WHERE id=?", LocalDate.class, id);
    }

    private long version(long id) {
        return jdbc.queryForObject("SELECT version FROM t_rd_task WHERE id=?", Long.class, id);
    }

    private String description(long id) {
        return jdbc.queryForObject("SELECT description FROM t_rd_task WHERE id=?", String.class, id);
    }
}
