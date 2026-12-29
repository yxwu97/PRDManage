package com.prdmanage.module.access;

import static com.prdmanage.module.auth.PasswordPolicy.DEFAULT_INITIAL_PASSWORD;
import static com.prdmanage.module.system.role.RoleTypes.COLLABORATOR;
import static com.prdmanage.module.system.role.RoleTypes.OPS_ENGINEER;
import static com.prdmanage.module.system.role.RoleTypes.PRODUCT_MANAGER;
import static com.prdmanage.module.system.role.RoleTypes.SYS_ADMIN;
import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.DefaultApplicationArguments;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

@EnabledIfEnvironmentVariable(named = "PRD_RBAC_IT", matches = "true")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@DirtiesContext
class RbacAuthorizationIntegrationTest {
    private static final String SCHEMA = "prdmanage_rbac_it";
    private static final long A = 984001, B = 984002, C = 984003, D = 984004;
    private static final long ORGANIZATION_TEST = 984005, EFFECTIVE_USER = 984019;
    private static final long USER_A = 984011, USER_B = 984012, USER_C = 984013, ADMIN = 984014;
    private static final long COCKPIT_USER = 984015, SELF_USER = 984016, ROLE_USER = 984017;
    private static final long TASK_USER = 984018, TASK_ROLE = 984024, DISABLED_ROLE = 984025;
    private static final long DEPT_ROLE = 984021, COCKPIT_ROLE = 984022, SELF_ROLE = 984023;
    private static final long SAME_NAME_FIRST = 984026, SAME_NAME_SECOND = 984027, INACTIVE = 984028;
    private static final long ISSUE = 984041, SELF_ISSUE = 984042;
    private static final long OLD_USER = 984051, OLD_PROMOTED = 984052, OLD_DEMOTED = 984053, EXPLICIT_NONE = 984054;
    private static final Map<String, String> CSV = Map.of("scope", "FILTERED_ALL", "format", "CSV");

    @Autowired JdbcClient jdbc;
    @Autowired ObjectMapper json;
    @Autowired RoleBootstrapReconciler reconciler;
    @LocalServerPort int port;

    private final HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build();
    private final String password = UUID.randomUUID().toString();
    private String hash;
    private boolean fixtureCreated;

    @DynamicPropertySource
    static void isolate(DynamicPropertyRegistry registry) {
        assertThat(System.getenv("PRD_DB_NAME")).as("需要独立 RBAC 验收库").isEqualTo(SCHEMA);
        var mysql = port("PRD_DB_PORT", 13327, 3306);
        var redis = port("PRD_REDIS_PORT", 16327, 6379);
        registry.add("spring.datasource.url", () -> "jdbc:mysql://127.0.0.1:" + mysql + "/" + SCHEMA
                + "?connectionTimeZone=UTC&forceConnectionTimeZoneToSession=true");
        registry.add("spring.data.redis.host", () -> "127.0.0.1");
        registry.add("spring.data.redis.port", () -> redis);
        String namespace = "rbac-it-" + UUID.randomUUID() + ":";
        registry.add("prdmanage.redis-prefix", () -> namespace);
    }

    @BeforeAll
    void prepare() {
        assertThat(jdbc.sql("SELECT DATABASE()").query(String.class).single()).isEqualTo(SCHEMA);
        fixtureCreated = true;
        hash = new BCryptPasswordEncoder().encode(password);
        for (long id : List.of(A, B, C, D, ORGANIZATION_TEST)) department(id);
        for (long id : List.of(DEPT_ROLE, COCKPIT_ROLE, SELF_ROLE, TASK_ROLE)) customRole(id);
        user(USER_A, A, false);
        user(USER_B, B, false);
        user(USER_C, C, false);
        user(ADMIN, D, true);
        user(COCKPIT_USER, D, false);
        user(SELF_USER, A, false);
        user(ROLE_USER, D, false);
        user(TASK_USER, A, false);
        bindUser(ADMIN, builtin("SYS_ADMIN"));
        for (long id : List.of(USER_A, USER_B, USER_C)) bindUser(id, DEPT_ROLE);
        bindUser(COCKPIT_USER, COCKPIT_ROLE);
        bindUser(SELF_USER, SELF_ROLE);
        bindUser(TASK_USER, TASK_ROLE);
        grant(DEPT_ROLE, "ISSUE", "DEPT_ONLY", "EXPORT");
        grant(COCKPIT_ROLE, "COCKPIT", "NOT_APPLICABLE", null);
        grant(SELF_ROLE, "ISSUE", "SELF", null);
        grant(TASK_ROLE, "RD_TASK", "SELF", "EXPORT");
        issue(ISSUE, USER_A, USER_B);
        issue(SELF_ISSUE, USER_C, SELF_USER);
        tasks();
    }

    @Test
    void departmentOwnersShareAnIssueAcrossTheTwoDepartments() throws Exception {
        for (long actor : List.of(USER_A, USER_B, USER_C)) {
            String token = login(actor);
            boolean visible = actor != USER_C;
            assertThat(get("/issues?q=RBAC-984041", token, 200).path("total").asInt()).isEqualTo(visible ? 1 : 0);
            var detail = get("/issues/" + ISSUE, token, visible ? 200 : 404);
            if (!visible) assertThat(detail.path("errorCode").asText()).isEqualTo("RESOURCE_NOT_FOUND");
            var csv = Map.of("scope", "FILTERED_ALL", "format", "CSV", "filters", Map.of("q", "RBAC-984041"));
            var common = Map.of("resource", "issues", "scope", "FILTERED_ALL", "format", "CSV",
                    "filters", Map.of("q", "RBAC-984041"));
            var dedicated = call("POST", "/issues/exports", token, csv, 200).body();
            assertThat(call("POST", "/exports", token, common, 200).body()).isEqualTo(dedicated);
            assertThat(dedicated.contains("RBAC-984041")).isEqualTo(visible);
        }
    }

    @Test
    void selfPermissionMasksOtherRecordsAndDeniesBothExportRoutes() throws Exception {
        String token = login(SELF_USER);
        var account = get("/auth/me", token, 200);
        assertThat(account.path("roleCodes").get(0).asText()).isEqualTo(roleCode(SELF_ROLE));
        assertThat(account.path("menus").get(0).asText()).isEqualTo("ISSUE");
        assertThat(account.path("permissions").path("ISSUE").get(0).asText()).isEqualTo("VIEW");
        assertThat(get("/issues?q=RBAC-", token, 200).path("total").asInt()).isEqualTo(1);
        get("/issues/" + SELF_ISSUE, token, 200);
        get("/issues/" + ISSUE, token, 404);
        forbidden(call("POST", "/issues", token, Map.of(), 403));
        forbidden(call("POST", "/issues/exports", token, CSV, 403));
        forbidden(call("POST", "/exports", token, Map.of("resource", "issues", "scope", "FILTERED_ALL", "format", "CSV"), 403));
    }

    @Test
    void taskOwnerCanReadTheirTaskWithTheOtherProjectHidden() throws Exception {
        String token = login(TASK_USER);
        var list = get("/tasks?mine=false&q=RBAC-TASK", token, 200);
        assertThat(list.path("total").asInt()).isEqualTo(1);
        assertThat(list.path("items").get(0).path("id").asText()).isEqualTo("984062");
        assertThat(list.path("items").get(0).get("projectName").textValue()).isEmpty();
        assertThat(get("/tasks/984062", token, 200).get("projectName").textValue()).isEmpty();
        get("/tasks/984063", token, 404);
        var csv = call("POST", "/tasks/exports", token,
                Map.of("scope", "FILTERED_ALL", "format", "CSV", "filters", Map.of("q", "RBAC-TASK")), 200).body();
        assertThat(csv).contains("RBAC-TASK-OWN").doesNotContain("RBAC-TASK-PRIVATE", "RBAC-PRIVATE-PROJECT");
    }

    @Test
    void nonAdminCockpitExcludesThePresalesSummaryAndTrend() throws Exception {
        String token = login(COCKPIT_USER);
        var summary = get("/cockpit/overview", token, 200);
        assertThat(summary.path("metrics").path("presalesSupports").isNull()).isTrue();
        get("/cockpit/projects", token, 200);
        get("/cockpit/issue-metrics", token, 200);
        get("/cockpit/alerts", token, 200);
        forbidden(call("GET", "/cockpit/presales-metrics", token, null, 403));
        forbidden(call("GET", "/roles", token, null, 403));
    }

    @Test
    void departmentAndDirectRoleWritesShareEffectiveAuthorization() throws Exception {
        String token = login(ADMIN);
        var department = get("/departments/" + D, token, 200);
        assertThat(department.path("memberCount").asInt()).isEqualTo(3);
        var assigned = data(call("POST", "/departments/" + D + "/roles", token,
                write(department.path("version").asText(), SELF_ROLE), 200));
        assertThat(assigned.path("roles").get(0).path("id").asText()).isEqualTo(Long.toString(SELF_ROLE));
        var member = get("/users/" + ROLE_USER + "/authorization", token, 200);
        assertThat(member.path("inheritedRoles").get(0).path("roleCode").asText()).isEqualTo(roleCode(SELF_ROLE));
        assertThat(get("/users?roleId=" + SELF_ROLE, token, 200).path("total").asInt()).isEqualTo(4);
        assertThat(get("/departments?roleId=" + SELF_ROLE, token, 200).path("total").asInt()).isEqualTo(1);
        assertThat(get("/departments/" + D + "/users", token, 200).path("total").asInt()).isEqualTo(3);
        var role = builtin("SYS_ADMIN");
        call("POST", "/departments/" + D + "/roles", token, write(assigned.path("version").asText(), role), 422);
        var changed = data(call("POST", "/users/" + ROLE_USER + "/roles", token,
                write(member.path("version").asText(), role), 200));
        assertThat(changed.path("systemAdmin").asBoolean()).isTrue();
        assertThat(readEpoch(ROLE_USER)).isEqualTo(1);
        var removed = data(call("POST", "/users/" + ROLE_USER + "/roles", token,
                Map.of("version", changed.path("version").asText(), "roleIds", List.of()), 200));
        assertThat(removed.path("systemAdmin").asBoolean()).isFalse();
        assertThat(readEpoch(ROLE_USER)).isEqualTo(2);
        call("POST", "/departments/" + D + "/roles", token,
                Map.of("version", assigned.path("version").asText(), "roleIds", List.of()), 200);
    }

    @Test
    void permitsRetainingAndRemovingDisabledAssignmentsButRejectsNewOnes() throws Exception {
        customRole(DISABLED_ROLE);
        jdbc.sql("UPDATE t_role SET status='DISABLED' WHERE id=:id").param("id", DISABLED_ROLE).update();
        bindUser(ROLE_USER, DISABLED_ROLE);
        jdbc.sql("INSERT INTO t_department_role(department_id,role_id,create_time) VALUES (:id,:role,UTC_TIMESTAMP(3))")
                .param("id", D).param("role", DISABLED_ROLE).update();

        String token = login(ADMIN);
        var user = get("/users/" + ROLE_USER, token, 200);
        var department = get("/departments/" + D, token, 200);
        var userRoles = "/users/" + ROLE_USER + "/roles";
        var departmentRoles = "/departments/" + D + "/roles";
        var userSaved = data(call("POST", userRoles, token, write(version(user), DEPT_ROLE, DISABLED_ROLE), 200));
        var departmentSaved = data(call("POST", departmentRoles, token,
                write(version(department), DEPT_ROLE, DISABLED_ROLE), 200));
        String disabled = Long.toString(DISABLED_ROLE);
        assertThat(userSaved.path("directRoles").findValuesAsText("id")).contains(disabled);
        assertThat(departmentSaved.path("roles").findValuesAsText("id")).contains(disabled);

        var otherUser = get("/users/" + USER_A, token, 200);
        var otherDepartment = get("/departments/" + A, token, 200);
        call("POST", "/users/" + USER_A + "/roles", token, write(version(otherUser), DISABLED_ROLE), 422);
        call("POST", "/departments/" + A + "/roles", token, write(version(otherDepartment), DISABLED_ROLE), 422);

        var userRemoved = data(call("POST", userRoles, token, write(version(userSaved), DEPT_ROLE), 200));
        var departmentRemoved = data(call("POST", departmentRoles, token, write(version(departmentSaved)), 200));
        assertThat(userRemoved.path("directRoles").findValuesAsText("id")).doesNotContain(disabled);
        assertThat(departmentRemoved.path("roles").isEmpty()).isTrue();
    }

    @Test
    void listAndDetailReturnTheSameOrderedActiveRoleUnion() throws Exception {
        long collaborator = builtin(COLLABORATOR);
        long product = builtin(PRODUCT_MANAGER);
        long operations = builtin(OPS_ENGINEER);
        setupEffectiveRoleFixture(collaborator, product, operations);
        String token = login(ADMIN);
        String filter = "/users?q=" + account(EFFECTIVE_USER) + "&roleId=";
        var result = get(filter + operations, token, 200);
        assertThat(result.path("total").asInt()).isOne();
        var listed = result.path("items").get(0);
        var detail = get("/users/" + EFFECTIVE_USER, token, 200);
        assertThat(listed.path("roles")).isEqualTo(detail.path("roles"));
        assertThat(ids(detail, "roles")).containsExactly(product, SAME_NAME_FIRST, SAME_NAME_SECOND,
                operations, collaborator);
        assertThat(detail.path("roles").get(1).path("name")).isEqualTo(detail.path("roles").get(2).path("name"));
        assertThat(ids(detail, "directRoles")).containsExactly(INACTIVE, product,
                SAME_NAME_FIRST, SAME_NAME_SECOND, collaborator);
        assertThat(ids(detail, "inheritedRoles")).containsExactly(operations, collaborator);
        assertThat(get(filter + INACTIVE, token, 200).path("total").asInt()).isZero();
    }

    private void setupEffectiveRoleFixture(long collaborator, long product, long operations) {
        user(EFFECTIVE_USER, ORGANIZATION_TEST, false);
        for (long role : List.of(SAME_NAME_FIRST, SAME_NAME_SECOND, INACTIVE)) customRole(role);
        jdbc.sql("UPDATE t_role SET sort_order=40 WHERE id IN (:roles)")
                .param("roles", List.of(SAME_NAME_FIRST, SAME_NAME_SECOND)).update();
        jdbc.sql("UPDATE t_role SET status='DISABLED' WHERE id=:id").param("id", INACTIVE).update();
        for (long role : List.of(SAME_NAME_SECOND, collaborator, INACTIVE, product, SAME_NAME_FIRST)) {
            bindUser(EFFECTIVE_USER, role);
        }
        for (long role : List.of(collaborator, operations, INACTIVE)) {
            jdbc.sql("INSERT INTO t_department_role(department_id,role_id,create_time) VALUES (:id,:role,UTC_TIMESTAMP(3))")
                    .param("id", ORGANIZATION_TEST).param("role", role).update();
        }
    }

    private static List<Long> ids(JsonNode record, String key) {
        return record.path(key).findValuesAsText("id").stream().map(Long::valueOf).toList();
    }

    @Test
    void createsOrdinaryAndAdministratorAccountsWithSixCharacterDefaults() throws Exception {
        String token = login(ADMIN);
        var adminRoles = Map.of("roleIds", List.of(builtin(SYS_ADMIN)));
        var legacyAdmin = Map.of("systemAdmin", true);
        for (var fields : List.of(Map.<String, Object>of(), adminRoles, legacyAdmin)) {
            boolean admin = !fields.isEmpty();
            for (String initial : Arrays.asList(null, DEFAULT_INITIAL_PASSWORD)) {
                var input = newUser("RBAC 默认密码", fields);
                if (initial != null) input.put("initialPassword", initial);
                var created = data(call("POST", "/users", token, input, 200));
                assertDefaultLogin(created, admin);
            }
        }
        var blank = data(call("POST", "/users", token, newUser("RBAC 空白密码",
                Map.of("initialPassword", " ")), 200));
        assertDefaultLogin(blank, false);
        assertPasswordValidation(call("POST", "/users", token, newUser("RBAC 短初始密码",
                Map.of("initialPassword", "12345")), 422), "initialPassword");
    }

    @Test
    void resetAndSelfChangeAcceptSixCharactersAndRejectFive() throws Exception {
        String admin = login(ADMIN);
        var user = data(call("POST", "/users", admin, newUser("RBAC 密码变更", Map.of()), 200));
        String account = user.path("userNo").asText();
        String path = "/users/" + user.path("id").asText() + "/password-reset";
        var rejectedReset = call("POST", path, admin,
                Map.of("version", version(user), "newPassword", "23456"), 422);
        assertThat(data(rejectedReset).path("errorCode").asText()).isEqualTo("VALIDATION_FAILED");
        String reset = "234567";
        call("POST", path, admin, Map.of("version", version(user), "newPassword", reset), 200);

        String token = login(account, reset).path("accessToken").asText();
        assertPasswordValidation(call("POST", "/auth/password", token,
                Map.of("currentPassword", reset, "newPassword", "34567"), 422), "newPassword");
        String changed = "345678";
        call("POST", "/auth/password", token, Map.of("currentPassword", reset, "newPassword", changed), 200);
        assertThat(login(account, changed).path("user").path("id")).isEqualTo(user.path("id"));
    }

    private Map<String, Object> newUser(String name, Map<String, ?> fields) {
        var input = new HashMap<String, Object>(fields);
        input.put("displayName", name);
        input.put("departmentId", ORGANIZATION_TEST);
        return input;
    }

    private void assertDefaultLogin(JsonNode created, boolean admin) throws Exception {
        assertThat(created.path("passwordSet").asBoolean()).isTrue();
        assertThat(created.path("systemAdmin").asBoolean()).isEqualTo(admin);
        var account = login(created.path("userNo").asText(), DEFAULT_INITIAL_PASSWORD).path("user");
        assertThat(account.path("id")).isEqualTo(created.path("id"));
        assertThat(account.path("systemAdmin").asBoolean()).isEqualTo(admin);
    }

    private void assertPasswordValidation(HttpResponse<String> response, String field) throws Exception {
        var error = data(response);
        assertThat(error.path("errorCode").asText()).isEqualTo("VALIDATION_FAILED");
        assertThat(error.path("fieldErrors").path(field).asText()).isNotBlank();
    }

    @Test
    void alignsOldAccountChangesWithoutOverwritingExplicitRoleDecisions() {
        user(OLD_USER, C, false);
        user(OLD_PROMOTED, C, true);
        user(OLD_DEMOTED, C, false);
        user(EXPLICIT_NONE, C, false);
        bindUser(OLD_DEMOTED, builtin("SYS_ADMIN"));
        jdbc.sql("""
                INSERT INTO t_operation_log(target_type,target_id,action,create_time)
                VALUES ('USER',:id,'UPDATE_USER_ROLES',UTC_TIMESTAMP(3))
                """).param("id", EXPLICIT_NONE).update();
        var args = new DefaultApplicationArguments(new String[0]);
        reconciler.run(args);
        reconciler.run(args);
        assertThat(directCodes(OLD_USER)).containsExactly("COLLABORATOR");
        assertThat(directCodes(OLD_PROMOTED)).containsExactly("SYS_ADMIN");
        assertThat(directCodes(OLD_DEMOTED)).doesNotContain("SYS_ADMIN");
        assertThat(directCodes(EXPLICIT_NONE)).isEmpty();
        assertThat(directCodes(SELF_USER)).containsExactly(roleCode(SELF_ROLE));
    }

    private long readEpoch(long id) {
        return jdbc.sql("SELECT session_epoch FROM t_user WHERE id=:id").param("id", id).query(Long.class).single();
    }

    private List<String> directCodes(long id) {
        return jdbc.sql("SELECT r.role_code FROM t_user_role ur JOIN t_role r ON r.id=ur.role_id WHERE ur.user_id=:id")
                .param("id", id).query(String.class).list();
    }

    private static Map<String, Object> write(String version, long... roles) {
        return Map.of("version", version, "roleIds", Arrays.stream(roles).mapToObj(Long::toString).toList());
    }

    private static String version(JsonNode record) {
        return record.path("version").asText();
    }

    private void issue(long id, long proposer, long owner) {
        jdbc.sql("""
                INSERT INTO t_issue(id,issue_no,title,type,status,proposed_by,proposed_on,problem_html,create_time,update_time)
                VALUES (:id,:code,'RBAC 合成工单','REQUIREMENT','IN_PROGRESS',:proposer,CURRENT_DATE(),'',
                    UTC_TIMESTAMP(3),UTC_TIMESTAMP(3))
                """).param("id", id).param("code", "RBAC-" + id).param("proposer", proposer).update();
        jdbc.sql("""
                INSERT INTO t_issue_participant(issue_id,user_id,role,create_time)
                VALUES (:id,:owner,'OWNER',UTC_TIMESTAMP(3))
                """).param("id", id).param("owner", owner).update();
    }

    private void tasks() {
        jdbc.sql("""
                INSERT INTO t_rd_project(id,project_no,name,manager_id,project_type,development_type,project_size,
                                         status,create_time,update_time)
                VALUES (984061,'RBAC-PRIVATE-PROJECT','RBAC-PRIVATE-PROJECT',:manager,'SOFTWARE','ITERATION','SMALL',
                        'IN_PROGRESS',UTC_TIMESTAMP(3),UTC_TIMESTAMP(3))
                """).param("manager", USER_B).update();
        jdbc.sql("""
                INSERT INTO t_rd_task(id,project_id,task_no,name,status,create_time,update_time) VALUES
                  (984062,984061,'RBAC-TASK-OWN','RBAC 自有任务','NOT_STARTED',UTC_TIMESTAMP(3),UTC_TIMESTAMP(3)),
                  (984063,984061,'RBAC-TASK-PRIVATE','RBAC 他人任务','NOT_STARTED',UTC_TIMESTAMP(3),UTC_TIMESTAMP(3))
                """).update();
        jdbc.sql("""
                INSERT INTO t_rd_task_participant(task_id,role,user_id,create_time)
                VALUES (984062,'OWNER',:owner,UTC_TIMESTAMP(3)),(984063,'OWNER',:other,UTC_TIMESTAMP(3))
                """).param("owner", TASK_USER).param("other", USER_C).update();
    }

    private void department(long id) {
        jdbc.sql("""
                INSERT INTO t_department(id,dept_no,name,status,create_time,update_time)
                VALUES (:id,:code,'RBAC 合成部门','ACTIVE',UTC_TIMESTAMP(3),UTC_TIMESTAMP(3))
                """).param("id", id).param("code", "RBAC-" + id).update();
    }

    private void user(long id, long department, boolean admin) {
        jdbc.sql("""
                INSERT INTO t_user(id,user_no,display_name,department_id,password_hash,status,is_system_admin,create_time,update_time)
                VALUES (:id,:no,'RBAC 合成用户',:dept,:hash,'ACTIVE',:admin,UTC_TIMESTAMP(3),UTC_TIMESTAMP(3))
                """).param("id", id).param("no", account(id)).param("dept", department)
                .param("hash", hash).param("admin", admin).update();
    }

    private void customRole(long id) {
        jdbc.sql("""
                INSERT INTO t_role(id,role_code,name,role_source,status,create_time,update_time)
                VALUES (:id,:code,'RBAC 合成角色','CUSTOM','ACTIVE',UTC_TIMESTAMP(3),UTC_TIMESTAMP(3))
                """).param("id", id).param("code", roleCode(id)).update();
    }

    private void grant(long role, String module, String scope, String action) {
        jdbc.sql("""
                INSERT INTO t_role_permission(role_id,module_code,permission_kind,permission_code,create_time)
                VALUES (:role,:module,'MENU','VISIBLE',UTC_TIMESTAMP(3)),(:role,:module,'ACTION','VIEW',UTC_TIMESTAMP(3))
                """).param("role", role).param("module", module).update();
        if (action != null) {
            jdbc.sql("""
                    INSERT INTO t_role_permission(role_id,module_code,permission_kind,permission_code,create_time)
                    VALUES (:role,:module,'ACTION',:action,UTC_TIMESTAMP(3))
                    """).param("role", role).param("module", module).param("action", action).update();
        }
        jdbc.sql("""
                INSERT INTO t_role_data_scope(role_id,module_code,scope_code,create_time,update_time)
                VALUES (:role,:module,:scope,UTC_TIMESTAMP(3),UTC_TIMESTAMP(3))
                """).param("role", role).param("module", module).param("scope", scope).update();
    }

    private void bindUser(long user, long role) {
        jdbc.sql("INSERT INTO t_user_role(user_id,role_id,create_time) VALUES (:user,:role,UTC_TIMESTAMP(3))")
                .param("user", user).param("role", role).update();
    }

    private long builtin(String code) {
        return jdbc.sql("SELECT id FROM t_role WHERE role_code=:code").param("code", code).query(Long.class).single();
    }

    @AfterAll
    void removeFixtures() {
        if (!fixtureCreated) return;
        jdbc.sql("DELETE FROM t_rd_task_participant WHERE task_id IN (984062,984063)").update();
        jdbc.sql("DELETE FROM t_rd_task WHERE id IN (984062,984063)").update();
        jdbc.sql("DELETE FROM t_rd_project WHERE id=984061").update();
        jdbc.sql("DELETE FROM t_issue_participant WHERE issue_id IN (984041,984042)").update();
        jdbc.sql("DELETE FROM t_issue WHERE id IN (984041,984042)").update();
        jdbc.sql("""
                DELETE FROM t_operation_log
                WHERE target_id BETWEEN 984001 AND 984054 OR actor_id BETWEEN 984011 AND 984054
                """).update();
        removeOrganizationFixtures();
        jdbc.sql("DELETE FROM t_user_role WHERE user_id BETWEEN 984011 AND 984054").update();
        jdbc.sql("DELETE FROM t_department_role WHERE department_id BETWEEN 984001 AND 984004").update();
        jdbc.sql("DELETE FROM t_user WHERE id BETWEEN 984011 AND 984054").update();
        jdbc.sql("DELETE FROM t_role WHERE id BETWEEN 984021 AND 984025").update();
        jdbc.sql("DELETE FROM t_department WHERE id BETWEEN 984001 AND 984004").update();
    }

    private void removeOrganizationFixtures() {
        jdbc.sql("""
                DELETE FROM t_operation_log WHERE actor_id IN (SELECT id FROM t_user WHERE department_id=:id)
                """).param("id", ORGANIZATION_TEST).update();
        jdbc.sql("""
                DELETE FROM t_user_role WHERE user_id IN (SELECT id FROM t_user WHERE department_id=:id)
                """).param("id", ORGANIZATION_TEST).update();
        jdbc.sql("DELETE FROM t_department_role WHERE department_id=:id").param("id", ORGANIZATION_TEST).update();
        jdbc.sql("DELETE FROM t_user WHERE department_id=:id").param("id", ORGANIZATION_TEST).update();
        jdbc.sql("DELETE FROM t_role WHERE id BETWEEN 984026 AND 984028").update();
        jdbc.sql("DELETE FROM t_department WHERE id=:id").param("id", ORGANIZATION_TEST).update();
    }

    private String login(long id) throws Exception {
        return login(account(id), password).path("accessToken").asText();
    }

    private JsonNode login(String account, String password) throws Exception {
        return data(call("POST", "/auth/login", null, Map.of("userNo", account, "password", password), 200));
    }

    private JsonNode get(String path, String token, int expected) throws Exception {
        var response = call("GET", path, token, null, expected);
        return data(response);
    }

    private JsonNode data(HttpResponse<String> response) throws Exception {
        return json.readTree(response.body()).path("data");
    }

    private void forbidden(HttpResponse<String> response) throws Exception {
        assertThat(data(response).path("errorCode").asText()).isEqualTo("OPERATION_FORBIDDEN");
    }

    private HttpResponse<String> call(String method, String path, String token, Object body, int expected) throws Exception {
        var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/api" + path))
                .timeout(Duration.ofSeconds(10));
        if (token != null) request.header("Authorization", "Bearer " + token);
        var payload = HttpRequest.BodyPublishers.noBody();
        if (body != null) {
            request.header("Content-Type", "application/json");
            payload = HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body));
        }
        var response = client.send(request.method(method, payload).build(), HttpResponse.BodyHandlers.ofString());
        assertThat(response.statusCode()).as("%s %s", method, path).isEqualTo(expected);
        return response;
    }

    private static String account(long id) {
        return "rbac-" + id;
    }

    private static String roleCode(long id) {
        return "RBAC_TEST_" + id;
    }

    private static int port(String key, int workspace, int defaultPort) {
        var value = System.getenv(key);
        assertThat(value).as(key + " 须为隔离端口").matches("[1-9][0-9]{0,4}");
        int port = Integer.parseInt(value);
        assertThat(port).isBetween(1024, 65535).isNotIn(workspace, defaultPort);
        return port;
    }
}
