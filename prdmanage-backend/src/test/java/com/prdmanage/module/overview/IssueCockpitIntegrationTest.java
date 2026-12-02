package com.prdmanage.module.overview;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.prdmanage.common.BusinessClock;
import com.prdmanage.common.CurrentUser;
import com.prdmanage.module.access.ObjectAccessService;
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
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.LongStream;
import java.util.stream.StreamSupport;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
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

@EnabledIfEnvironmentVariable(named = "PRD_COCKPIT_IT", matches = "true")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@DirtiesContext
class IssueCockpitIntegrationTest {
    private static final LocalDate DAY = LocalDate.of(2028, 2, 29);
    private static final String SCHEMA = "prdmanage_cockpit_it";
    private static final long ALICE = 991101;
    private static final long BOB = 991102;
    private static final long RETIRED = 991103;
    private static final long RD = 991121;
    private static final long RD_RISK = 991122;
    private static final long INTEGRATION = 991123;
    private static final long EMPTY = 991124;
    private static final long YESTERDAY = 991141;
    private static final long AT_THRESHOLD = 991142;
    private static final long ABOVE_THRESHOLD = 991143;
    private static final long LATE_APPLICATION = 991149;
    private static final long DISABLED_PRIORITY = 991180;

    @Autowired JdbcClient jdbc;
    @Autowired ObjectMapper json;
    @Autowired FixedBusinessClock clock;
    @Autowired ObjectAccessService access;
    @LocalServerPort int port;

    private final HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build();
    private final String password = UUID.randomUUID().toString();
    private String adminToken;
    private String readerToken;
    private boolean fixtureCreated;

    @DynamicPropertySource
    static void isolation(DynamicPropertyRegistry registry) throws IOException {
        assertThat(System.getenv("PRD_DB_NAME")).as("独立验收库名").isEqualTo(SCHEMA);
        int mysql = isolatedPort("PRD_DB_PORT", 13327);
        int redis = isolatedPort("PRD_REDIS_PORT", 16327);
        Path files = Files.createTempDirectory("prd-cockpit-it-").toRealPath();
        files.toFile().deleteOnExit();
        registry.add("spring.datasource.url", () -> "jdbc:mysql://127.0.0.1:" + mysql + "/" + SCHEMA
                + "?connectionTimeZone=UTC&forceConnectionTimeZoneToSession=true");
        registry.add("spring.data.redis.host", () -> "127.0.0.1");
        registry.add("spring.data.redis.port", () -> redis);
        String prefix = "cockpit-it-" + UUID.randomUUID() + ":";
        registry.add("prdmanage.redis-prefix", () -> prefix);
        registry.add("prdmanage.files.root", files::toString);
        registry.add("prdmanage.files.cleanup-interval", () -> "PT24H");
        registry.add("prdmanage.cockpit.issue-super-overdue-days", () -> "7");
        registry.add("prdmanage.auth.login-account-limit", () -> "20");
    }

    private static int isolatedPort(String name, int workspacePort) {
        assertThat(System.getenv(name)).as(name + " 须显式使用隔离端口").matches("[1-9][0-9]{0,4}");
        int port = Integer.parseInt(System.getenv(name));
        assertThat(port).isBetween(1024, 65535).isNotEqualTo(workspacePort);
        return port;
    }

    @BeforeAll
    void prepare() throws Exception {
        assertThat(jdbc.sql("SELECT DATABASE()").query(String.class).single()).isEqualTo(SCHEMA);
        assertThat(jdbc.sql("SELECT COUNT(*) FROM t_issue").query(Integer.class).single()).isZero();
        fixtureCreated = true;
        String hash = new BCryptPasswordEncoder().encode(password);
        user(ALICE, "CK-ALICE", true, hash);
        user(BOB, "CK-BOB", false, hash);
        projects();
        workItems();
        issues();
    }

    @BeforeEach
    void authenticate() throws Exception {
        clock.day = DAY;
        adminToken = login("CK-ALICE");
        readerToken = login("CK-BOB");
    }

    @Test
    void reportsCurrentAndHistoryByOwnerAndExcludesInvalidDueDates() throws Exception {
        var summary = get("issue-metrics", "", adminToken, 200);
        assertThat(summary.path("asOf").asText()).isEqualTo("2028-02-28T16:05:00Z");
        assertThat(summary.path("businessDate").asText()).isEqualTo(DAY.toString());
        assertThat(summary.path("superOverdueDays").asInt()).isEqualTo(7);
        assertThat(summary.path("overdue").asInt()).isEqualTo(4);
        assertThat(summary.path("superOverdue").asInt()).isEqualTo(2);
        assertThat(summary.path("missingEndDateCount").asInt()).isOne();
        assertOwner(summary, ALICE, "CK-ALICE", 2, 0);
        assertOwner(summary, BOB, "CK-BOB", 2, 1);
        assertOwner(summary, null, null, 1, 1);
        assertThat(strings(summary.path("ownerOptions"), "userNo")).containsExactly("CK-ALICE", "CK-BOB");
        assertDaily(summary.path("daily"));

        var bob = get("issue-metrics", "?ownerId=" + BOB, adminToken, 200);
        assertThat(bob.path("overdue").asInt()).isEqualTo(4);
        assertThat(bob.path("daily").get(29).path("overdue").asInt()).isEqualTo(2);
        assertThat(bob.path("daily").get(24).path("overdue").asInt()).isOne();
        assertThat(bob.path("missingEndDateCount").asInt()).isZero();
        assertThat(bob.path("monthly").get(11).path("count").asInt()).isEqualTo(5);

        var unassigned = get("issue-metrics", "?unassigned=true", adminToken, 200);
        assertThat(unassigned.path("daily").get(29).path("overdue").asInt()).isOne();
        assertThat(unassigned.path("missingEndDateCount").asInt()).isOne();
        var empty = get("issue-metrics", "?projectType=RD_PROJECT&projectId=" + EMPTY, adminToken, 200);
        assertThat(empty.path("overdue").asInt()).isZero();
        assertThat(empty.path("daily").size()).isEqualTo(30);
        assertThat(empty.path("monthly").size()).isEqualTo(12);
        assertThat(strings(empty.path("daily"), "overdue")).containsOnly("0");
        assertThat(strings(empty.path("monthly"), "count")).containsOnly("0");
        System.out.printf("V06/V07 current=4 super=2 historical=30 missing=1 byOwner=2/2/1%n");
        System.out.printf("V06/V07 fixed-date response=%s%n", summary);
    }

    @Test
    void reportsCurrentOwnerCountsAndFiltersInactiveOptions() throws Exception {
        retireUser();
        try {
            addCompletionFixtures();
            var summary = get("issue-metrics", "", adminToken, 200);
            assertOwnerCounts(summary, ALICE, 0, 1, 2);
            assertOwnerCounts(summary, BOB, 2, 3, 3);
            assertOwner(summary, RETIRED, "CK-RETIRED", 0, 0);
            assertOwnerCounts(summary, RETIRED, 3, 1, 2);
            assertThat(strings(summary.path("ownerOptions"), "userNo")).containsExactly("CK-ALICE", "CK-BOB");
            assertThat(strings(summary.path("ownerOptions"), "status")).containsOnly("ACTIVE");
            var all = get("issue-metrics", "?includeInactive=true", adminToken, 200).path("ownerOptions");
            assertThat(strings(all, "userNo")).containsExactly("CK-ALICE", "CK-BOB", "CK-RETIRED");
            assertThat(find(all, "userId", RETIRED).path("status").asText()).isEqualTo("DISABLED");
            System.out.println("V03/V04 completion precedence, month bounds, open counts and disabled owner verified");
        } finally {
            removeCompletionFixtures();
        }
    }

    @Test
    void drillsFromTopLevelAndEachOwnerWithoutDoubleCountingSharedIssue() throws Exception {
        long id = 991178L;
        issue(id, "IN_PROGRESS", DAY.minusDays(20), DAY.minusDays(8), null, null, EMPTY, null);
        try {
            participant(id, ALICE, "OWNER");
            participant(id, BOB, "OWNER");
            assertSharedIssueTotals(0, 1);
            jdbc.sql("UPDATE t_issue SET status='RESOLVED',resolved_on=:day WHERE id=:id")
                    .param("day", DAY).param("id", id).update();
            assertSharedIssueTotals(1, 0);
        } finally {
            jdbc.sql("DELETE FROM t_issue_participant WHERE issue_id=:id").param("id", id).update();
            jdbc.sql("DELETE FROM t_issue WHERE id=:id").param("id", id).update();
        }
    }

    private void assertSharedIssueTotals(int completed, int unresolved) throws Exception {
        var summary = get("issue-metrics", "?projectType=RD_PROJECT&projectId=" + EMPTY, adminToken, 200);
        var filters = Map.of("overdue", "status=&overdue=true", "superOverdue", "status=&superOverdue=true",
                "monthCompleted", "status=RESOLVED,CLOSED&completedFrom=" + DAY.withDayOfMonth(1) + "&completedTo=" + DAY,
                "unresolvedCount", "status=UNASSIGNED,IN_PROGRESS", "openCount", "status=UNASSIGNED,IN_PROGRESS,RESOLVED");
        var expected = Map.of("overdue", 1, "superOverdue", 1, "monthCompleted", completed,
                "unresolvedCount", unresolved, "openCount", 1);
        for (var entry : filters.entrySet()) {
            String metric = entry.getKey();
            String query = "?rdProjectId=" + EMPTY + "&" + entry.getValue();
            assertThat(summary.path(metric).asInt(-1)).as(metric).isEqualTo(expected.get(metric));
            assertThat(issueTotal(query)).as(metric).isEqualTo(expected.get(metric));
            for (long owner : List.of(ALICE, BOB)) {
                var row = find(summary.path("byOwner"), "ownerId", owner);
                assertThat(row.path(metric).asInt(-1)).as(metric).isEqualTo(expected.get(metric));
                assertThat(issueTotal(query + "&ownerId=" + owner)).as(metric).isEqualTo(expected.get(metric));
            }
        }
    }

    private int issueTotal(String query) throws Exception {
        return send(base("/api/issues" + query).header("Authorization", "Bearer " + adminToken).GET().build(), 200)
                .path("total").asInt(-1);
    }

    @Test
    void loadsOrderedDailySeriesAndDeduplicatesMonthlyScope() throws Exception {
        retireUser();
        try {
            issue(991176L, "CLOSED", DAY.minusDays(5), null, null, null, null, null);
            participant(991176L, RETIRED, "OWNER");
            String owners = "&unassigned=true&ownerIds=" + BOB + "&ownerIds=" + ALICE + "&ownerIds=" + BOB;
            var full = get("issue-metrics", "?includeTotal=true" + owners, adminToken, 200);
            assertSeries(full, List.of("TOTAL", "UNASSIGNED", Long.toString(BOB), Long.toString(ALICE)), 4, 1, 2, 2);
            assertDaily(full.path("daily"));
            assertMonth(full.path("monthly").get(11), "2028-02", 10, "2027-02", 1);
            assertThat(full.path("missingEndDateCount").asInt()).isEqualTo(2);
            var union = get("issue-metrics", "?includeTotal=false" + owners, adminToken, 200);
            assertSeries(union, List.of("UNASSIGNED", Long.toString(BOB), Long.toString(ALICE)), 1, 2, 2);
            assertMonth(union.path("monthly").get(11), "2028-02", 9, "2027-02", 1);
            assertThat(union.path("missingEndDateCount").asInt()).isOne();
            var retired = get("issue-metrics", "?includeTotal=false&unassigned=false&ownerIds=" + RETIRED, adminToken, 200);
            assertSeries(retired, List.of(Long.toString(RETIRED)), 0);
            assertThat(strings(retired.path("daily"), "overdue")).containsOnly("0");
            assertMonth(retired.path("monthly").get(11), "2028-02", 1, "2027-02", 0);
            System.out.println("V04 grouped series 4/1/2/2, February total/union 10/9 and missing dates 2/1 verified");
        } finally {
            removeCompletionFixtures();
        }
    }

    @Test
    void validatesNewAndLegacyQueryModes() throws Exception {
        String legacy = "?ownerId=" + BOB;
        String tooMany = LongStream.rangeClosed(1, 21).mapToObj(id -> "ownerIds=" + id)
                .collect(Collectors.joining("&", "?", ""));
        for (String invalid : List.of(legacy + "&ownerIds=" + ALICE, legacy + "&ownerIds=",
                legacy + "&includeTotal=false", "?includeTotal=false", "?ownerIds=0", "?ownerIds=",
                "?ownerIds=01", "?ownerIds=9223372036854775808", "?ownerIds=" + BOB + "," + ALICE,
                "?ownerIds=9000000000&includeTotal=true", tooMany, "?includeInactive=1", "?includeTotal=1",
                "?includeTotal=true&unassigned=FALSE", "?unassigned=false", "?includeInactive=true&unassigned=false")) {
            assertError("issue-metrics", invalid, adminToken, 422, "VALIDATION_FAILED");
        }
        var unknown = get("issue-metrics", "?ownerId=9000000000", adminToken, 200);
        assertThat(strings(unknown.path("daily"), "overdue")).containsOnly("0");
        var deduped = get("issue-metrics", legacy.replace("ownerId", "ownerIds") + ("&ownerIds=" + BOB).repeat(21),
                adminToken, 200);
        assertSeries(deduped, List.of(Long.toString(BOB)), 2);
        System.out.println("V04 422 validation, 20 unique owners cap, duplicate IDs, legacy unknown owner verified");
    }

    @Test
    void explainsOwnerAggregatesOnIsolatedFixtures() {
        var query = new OverviewQuery(access, new CurrentUser(ALICE, "CK-ALICE", "验收管理员", true))
                .put("ownerIds", List.of(ALICE, BOB)).put("day", DAY).put("monthStart", DAY.withDayOfMonth(1))
                .put("historyStart", DAY.minusDays(29)).put("historyEnd", DAY.minusDays(1)).put("superOverdueDays", 7);
        String scope = CockpitSql.issueScope(query, null);
        explain(query, "分人统计", "WITH " + scope + IssueCockpitReader.OWNER_SUMMARY);
        explain(query, "当日多责任人", "WITH " + scope + IssueCockpitReader.CURRENT_BY_OWNERS);
        explain(query, "历史多责任人", "WITH RECURSIVE " + scope + IssueCockpitReader.DAILY_BY_OWNERS);
    }

    private void explain(OverviewQuery query, String label, String sql) {
        var plan = query.bind(jdbc, "EXPLAIN ANALYZE " + sql).query(String.class).list();
        assertThat(String.join("\n", plan)).contains("actual time=");
        System.out.printf("V07 EXPLAIN ANALYZE %s%n%s%n", label, String.join("\n", plan));
    }

    @Test
    void providesOrdinaryAndSuperAlertsWithConsistentProjectAndOwnerFilters() throws Exception {
        var all = get("alerts", "?pageSize=20", adminToken, 200);
        var items = all.path("page").path("items");
        assertThat(strings(items, "objectType")).contains("ISSUE", "RD_TASK", "INTEGRATION_TASK", "INTEGRATION_PROJECT");
        var dual = find(items, "objectId", YESTERDAY);
        assertThat(dual.path("projectKey").path("targetId").asText()).isEqualTo(Long.toString(RD));
        assertThat(dual.path("overdueDays").asInt()).isOne();
        assertThat(dual.path("dueDate").asText()).isEqualTo(DAY.minusDays(1).toString());
        assertThat(strings(dual.path("owners"), "userId")).containsExactly(Long.toString(ALICE), Long.toString(BOB));
        assertThat(find(items, "objectId", AT_THRESHOLD).path("superOverdue").asBoolean()).isFalse();
        var unlinked = find(items, "objectId", ABOVE_THRESHOLD);
        assertThat(unlinked.path("superOverdue").asBoolean()).isTrue();
        assertThat(unlinked.path("projectKey").isNull()).isTrue();
        assertThat(strings(items, "objectId")).doesNotContain("991144", "991145");

        String filter = "?category=OVERDUE&objectType=ISSUE";
        var owned = get("alerts", filter + "&ownerId=" + BOB, adminToken, 200);
        assertThat(owned.path("page").path("total").asInt()).isEqualTo(2);
        assertThat(owned.path("counts").path("overdue").asInt()).isEqualTo(2);
        var unassigned = get("alerts", filter + "&unassigned=true", adminToken, 200);
        assertThat(strings(unassigned.path("page").path("items"), "objectId")).containsExactly(Long.toString(ABOVE_THRESHOLD));
        var selected = get("alerts", filter + "&projectType=INTEGRATION_PROJECT&projectId=" + INTEGRATION, adminToken, 200);
        assertThat(selected.path("page").path("total").asInt()).isOne();
        assertThat(find(selected.path("page").path("items"), "objectId", YESTERDAY)
                .path("projectKey").path("targetType").asText()).isEqualTo("INTEGRATION_PROJECT");
        var thisWeek = get("alerts", "?category=DUE_THIS_WEEK", adminToken, 200);
        assertThat(strings(thisWeek.path("page").path("items"), "objectType")).containsExactly("RD_TASK");
        var overview = get("overview", "", adminToken, 200);
        assertThat(strings(overview.path("priorityAlerts"), "objectId")).contains(Long.toString(LATE_APPLICATION));
        assertThat(overview.path("metrics").path("overdueTasks").path("rdTask").asInt()).isOne();
        assertThat(overview.path("metrics").path("overdueTasks").path("integrationTask").asInt()).isOne();
        assertThat(overview.path("metrics").path("warranty90").path("devices").asInt()).isOne();
        assertThat(overview.path("metrics").path("rdProjectHealth").path("healthy").asInt()).isEqualTo(2);
        assertThat(overview.path("metrics").path("rdProjectHealth").path("highRisk").asInt()).isOne();
        var health = get("alerts", "?category=OVERDUE&health=AT_RISK", adminToken, 200);
        assertThat(strings(health.path("page").path("items"), "objectType")).containsExactly("RD_TASK");
        assertThat(health.path("counts").path("affectedProjects").asInt()).isOne();
        System.out.printf("V06 dual-project precedence, unassigned, owner, health and legacy source counts match%n");
    }

    @Test
    void returnsAlertFieldsFromAllSixSources() throws Exception {
        LocalDate yesterday = DAY.minusDays(1);
        try {
            addAlertFieldFixtures(yesterday);
            var response = get("alerts", "?pageSize=20", adminToken, 200);
            var rows = response.path("page").path("items");
            var issue = issueDetail(ABOVE_THRESHOLD, adminToken);
            var issueAlert = find(rows, "objectId", ABOVE_THRESHOLD);
            for (String field : List.of("status", "priorityLabel", "proposedOn", "expectedCompletionDate",
                    "requiredCompletionDate")) {
                assertThat(issueAlert.path(field)).as(field).isEqualTo(issue.path(field));
            }
            assertThat(issueAlert.path("priorityLabel").asText()).isNotBlank();
            assertAlertFields(find(rows, "objectId", RD_RISK), null, "IN_PROGRESS", null, yesterday, null);
            assertAlertFields(find(rows, "objectId", 991130L), null, null, null, null, yesterday);
            assertAlertFields(find(rows, "objectId", 991131L), priorityLabel("RD_TASK_PRIORITY"),
                    "IN_PROGRESS", null, yesterday, null);
            assertAlertFields(find(rows, "objectId", 991133L), null, "IN_PROGRESS", null, yesterday, null);
            var warranty = find(rows, "objectId", INTEGRATION);
            assertAlertFields(warranty, null, "ACCEPTED", null, null, null);
            assertThat(warranty.path("dueDate").asText()).isEqualTo(DAY.plusDays(5).toString());
            var overview = get("overview", "", adminToken, 200);
            assertThat(find(overview.path("priorityAlerts"), "objectId", LATE_APPLICATION).path("proposedOn").asText())
                    .isEqualTo(DAY.minusDays(5).toString());
        } finally {
            removeAlertFieldFixtures();
        }
    }

    private static void assertAlertFields(JsonNode row, String priority, String status, LocalDate proposed,
                                          LocalDate expected, LocalDate required) {
        assertThat(row.path("priorityLabel").asText(null)).isEqualTo(priority);
        assertThat(row.path("status").asText(null)).isEqualTo(status);
        assertThat(row.path("proposedOn").asText(null)).isEqualTo(java.util.Objects.toString(proposed, null));
        assertThat(row.path("expectedCompletionDate").asText(null)).isEqualTo(java.util.Objects.toString(expected, null));
        assertThat(row.path("requiredCompletionDate").asText(null)).isEqualTo(java.util.Objects.toString(required, null));
    }

    private void addAlertFieldFixtures(LocalDate due) {
        jdbc.sql("UPDATE t_rd_project SET planned_end_date=:due WHERE id=:id")
                .param("due", due).param("id", RD_RISK).update();
        jdbc.sql("""
                INSERT INTO t_rd_task_package(id,project_id,package_no,name,issued_by,issued_on,due_date,create_time,update_time)
                VALUES(991130,:project,'CK-PACKAGE','预警验收任务包',:issuer,:issued,:due,UTC_TIMESTAMP(3),UTC_TIMESTAMP(3))
                """).param("project", RD_RISK).param("issuer", ALICE).param("issued", due.minusDays(5)).param("due", due).update();
        jdbc.sql("UPDATE t_rd_task SET package_id=991130,priority_item_id=:priority WHERE id=991131")
                .param("priority", Long.parseLong(priorityId("RD_TASK_PRIORITY", "HIGH"))).update();
        jdbc.sql("UPDATE t_issue SET priority_item_id=:priority WHERE id=:id")
                .param("priority", Long.parseLong(dictionaryPriority("HIGH"))).param("id", ABOVE_THRESHOLD).update();
    }

    private void removeAlertFieldFixtures() {
        jdbc.sql("UPDATE t_issue SET priority_item_id=NULL WHERE id=:id").param("id", ABOVE_THRESHOLD).update();
        jdbc.sql("UPDATE t_rd_task SET package_id=NULL,priority_item_id=NULL WHERE id=991131").update();
        jdbc.sql("DELETE FROM t_rd_task_package WHERE id=991130").update();
        jdbc.sql("UPDATE t_rd_project SET planned_end_date=NULL WHERE id=:id").param("id", RD_RISK).update();
    }

    @Test
    void comparesNaturalMonthsWithMatchedDayCutoffsAndReturnsStructuredErrors() throws Exception {
        var leap = get("issue-metrics", "", adminToken, 200).path("monthly");
        assertThat(leap).hasSize(12);
        assertThat(leap.get(0).path("month").asText()).isEqualTo("2027-03");
        assertMonth(leap.get(10), "2028-01", 1, "2027-01", 1);
        assertMonth(leap.get(11), "2028-02", 9, "2027-02", 1);
        assertThat(leap.get(11).path("throughDate").asText()).isEqualTo("2028-02-29");
        assertThat(leap.get(11).path("previousThroughDate").asText()).isEqualTo("2027-02-28");

        clock.day = DAY.plusMonths(1).withDayOfMonth(15);
        adminToken = login("CK-ALICE");
        readerToken = login("CK-BOB");
        var march = get("issue-metrics", "", adminToken, 200).path("monthly");
        assertMonth(march.get(11), "2028-03", 1, "2027-03", 1);
        assertThat(march.get(11).path("throughDate").asText()).isEqualTo("2028-03-15");
        assertThat(march.get(11).path("previousThroughDate").asText()).isEqualTo("2027-03-15");
        assertError("issue-metrics", "", readerToken, 403, "OPERATION_FORBIDDEN");
        assertError("alerts", "", readerToken, 403, "OPERATION_FORBIDDEN");
        assertError("issue-metrics", "?projectId=" + RD, adminToken, 422, "VALIDATION_FAILED");
        assertError("issue-metrics", "?projectType=RD_PROJECT&projectId=800", adminToken, 404, "RESOURCE_NOT_FOUND");
        assertError("issue-metrics", "?ownerId=0", adminToken, 422, "VALIDATION_FAILED");
        assertError("issue-metrics", "?ownerId=" + BOB + "&unassigned=true", adminToken, 422, "VALIDATION_FAILED");
        assertError("alerts", "?unassigned=true", adminToken, 422, "VALIDATION_FAILED");
        System.out.printf("V07 business-date leaps, complete January, matched March 15 and 403/404/422 validated%n");
    }

    @Test
    void workbenchCountsVisibleIssuesByCurrentOwnerAndConsistentPeriods() throws Exception {
        retireUser();
        participant(991144, RETIRED, "OWNER");
        try {
            var response = workbenchIssues("", adminToken, 200);
            assertThat(response.path("asOf").asText()).isEqualTo("2028-02-28T16:05:00Z");
            assertThat(response.path("businessDate").asText()).isEqualTo(DAY.toString());
            assertThat(response.path("openCount").asInt()).isEqualTo(13);
            var current = response.path("currentByOwner");
            assertCurrentOwner(find(current, "userId", ALICE), "CK-ALICE", 2, 2);
            assertCurrentOwner(find(current, "userId", BOB), "CK-BOB", 3, 2);
            assertCurrentOwner(find(current, "userId", RETIRED), "CK-RETIRED", 1, 0);
            assertCurrentOwner(unassigned(current), null, 9, 1);
            assertPeriods(response.path("periods"));
            assertThat(response.path("monthly")).isEqualTo(get("issue-metrics", "", adminToken, 200).path("monthly"));
            var limited = workbenchIssues("", readerToken, 200);
            assertThat(limited.path("openCount").asInt()).isEqualTo(12);
            assertThat(limited.path("periods").path("month").path("total").asInt()).isEqualTo(8);
            assertThat(limited.path("monthly").get(11).path("count").asInt()).isEqualTo(8);
            assertCurrentOwner(find(limited.path("currentByOwner"), "userId", BOB), "CK-BOB", 2, 1);
            assertThat(strings(limited.path("recent").path("items"), "id")).containsExactly("991144", "991141");
            System.out.println("V06 workbench open 13/12, month 9/8, year 10, owner groups and leap-month trend match.");
        } finally {
            jdbc.sql("DELETE FROM t_issue_participant WHERE user_id=:id").param("id", RETIRED).update();
            jdbc.sql("DELETE FROM t_user WHERE id=:id").param("id", RETIRED).update();
        }
    }

    @Test
    void workbenchRecentUsesOwnerPriorityAndStablePagination() throws Exception {
        jdbc.sql("""
                UPDATE t_issue i
                JOIN t_dictionary_item p ON p.item_code='LOW'
                JOIN t_dictionary d ON d.id=p.dictionary_id AND d.dict_code='ISSUE_PRIORITY'
                SET i.priority_item_id=p.id WHERE i.id=:id
                """).param("id", YESTERDAY).update();
        try {
            var defaults = workbenchIssues("", adminToken, 200).path("recent");
            assertThat(defaults.path("pageNum").asInt()).isOne();
            assertThat(defaults.path("pageSize").asInt()).isEqualTo(10);
            assertThat(defaults.path("total").asInt()).isEqualTo(2);
            assertThat(strings(defaults.path("items"), "id")).containsExactly("991142", "991141");
            var priority = workbenchIssues("?sort=PRIORITY&pageSize=20", adminToken, 200).path("recent");
            var first = priority.path("items").get(0);
            assertThat(strings(priority.path("items"), "id")).containsExactly("991141", "991142");
            assertThat(first.path("issueNo").asText()).isEqualTo("CK-991141");
            assertThat(first.path("type").asText()).isEqualTo("BUG");
            assertThat(first.path("status").asText()).isEqualTo("IN_PROGRESS");
            assertThat(first.path("proposedOn").asText()).isEqualTo(DAY.minusDays(25).toString());
            assertThat(first.path("version").asText()).isEqualTo("0");
            assertThat(first.path("priorityItemId").isTextual()).isTrue();
            assertThat(first.path("priorityLabel").asText()).isNotBlank();
            var next = workbenchIssues("?pageNum=2", adminToken, 200).path("recent");
            assertThat(next.path("items")).isEmpty();
            assertThat(next.path("total").asInt()).isEqualTo(2);
            assertThat(workbenchIssues("?sort=invalid", adminToken, 422).path("errorCode").asText())
                    .isEqualTo("VALIDATION_FAILED");
            assertThat(workbenchIssues("?pageSize=5", adminToken, 422).path("errorCode").asText())
                    .isEqualTo("VALIDATION_FAILED");
            System.out.println("V06 recent current OWNER only, application / priority order, nulls last and page/422 match.");
        } finally {
            jdbc.sql("UPDATE t_issue SET priority_item_id=NULL WHERE id=:id").param("id", YESTERDAY).update();
        }
    }

    @Test
    void workbenchPriorityPatchHonorsWriteScopeAndAudit() throws Exception {
        String high = dictionaryPriority("HIGH");
        String low = dictionaryPriority("LOW");
        var before = issueDetail(AT_THRESHOLD, readerToken);
        try {
            assertPriorityFailures(high);
            var saved = priorityPatch(AT_THRESHOLD, priorityPayload("0", high), readerToken, 200);
            assertThat(saved.path("status").asText()).isEqualTo("RESOLVED");
            assertThat(saved.path("version").asText()).isEqualTo("1");
            assertThat(saved.path("priorityItemId").asText()).isEqualTo(high);
            var detail = issueDetail(AT_THRESHOLD, readerToken);
            assertThat(detail.path("problemHtml")).isEqualTo(before.path("problemHtml"));
            assertThat(detail.path("transitions")).isEqualTo(before.path("transitions"));
            assertThat(priorityPatch(AT_THRESHOLD, priorityPayload("1", high), readerToken, 200)
                    .path("version").asText()).isEqualTo("1");
            assertThat(priorityPatch(AT_THRESHOLD, priorityPayload("0", null), readerToken, 409)
                    .path("errorCode").asText()).isEqualTo("VERSION_CONFLICT");
            assertThat(priorityPatch(AT_THRESHOLD, priorityPayload("1", null), readerToken, 200)
                    .path("priorityItemId").isNull()).isTrue();
            priorityPatch(YESTERDAY, priorityPayload("0", low), adminToken, 200);
            var sorted = workbenchIssues("?sort=PRIORITY", adminToken, 200).path("recent").path("items");
            assertThat(strings(sorted, "id")).containsExactly(Long.toString(YESTERDAY), Long.toString(AT_THRESHOLD));
            assertThat(sorted.get(1).path("version").asText()).isEqualTo("2");
            assertPriorityAudit(high);
            assertRetiredPriorityRetention();
        } finally {
            jdbc.sql("UPDATE t_issue SET priority_item_id=NULL,version=0 WHERE id IN (:ids)")
                    .param("ids", List.of(AT_THRESHOLD, YESTERDAY)).update();
            jdbc.sql("DELETE FROM t_dictionary_item WHERE id=:id").param("id", DISABLED_PRIORITY).update();
        }
        System.out.println("V06 priority: visible non-OWNER allowed, locked version, no-op, null ordering, failures and audit verified.");
    }

    private void assertPriorityFailures(String high) throws Exception {
        assertThat(priorityPatch(LATE_APPLICATION, priorityPayload("0", high), readerToken, 404)
                .path("errorCode").asText()).isEqualTo("RESOURCE_NOT_FOUND");
        assertThat(priorityPatch(991146L, priorityPayload("0", high), readerToken, 409)
                .path("errorCode").asText()).isEqualTo("INVALID_TRANSITION");
        assertThat(priorityPatch(AT_THRESHOLD, json.createObjectNode().put("version", "0"), readerToken, 422)
                .path("fieldErrors").has("priorityItemId")).isTrue();
        assertThat(priorityPatch(AT_THRESHOLD, json.createObjectNode().putNull("priorityItemId"), readerToken, 422)
                .path("fieldErrors").has("version")).isTrue();
        jdbc.sql("""
                INSERT INTO t_dictionary_item(id,dictionary_id,item_code,label,status,sort_order,create_time,update_time)
                SELECT :id,d.id,'CK-RETIRED','停用验收优先级','DISABLED',1,UTC_TIMESTAMP(3),UTC_TIMESTAMP(3)
                FROM t_dictionary d WHERE d.dict_code='ISSUE_PRIORITY'
                """).param("id", DISABLED_PRIORITY).update();
        assertThat(priorityPatch(AT_THRESHOLD, priorityPayload("0", Long.toString(DISABLED_PRIORITY)), readerToken, 422)
                .path("fieldErrors").has("priorityItemId")).isTrue();
    }

    private void assertPriorityAudit(String high) throws Exception {
        var audit = jdbc.sql("""
                SELECT change_summary FROM t_operation_log
                WHERE target_type='ISSUE' AND target_id=:issue AND action='UPDATE_PRIORITY' AND actor_id=:actor ORDER BY id
                """).param("issue", AT_THRESHOLD).param("actor", BOB).query(String.class).list();
        assertThat(audit).hasSize(2);
        assertThat(json.readTree(audit.get(0)).path("priorityItemIdAfter").asText()).isEqualTo(high);
        assertThat(json.readTree(audit.get(1)).path("priorityItemIdBefore").asText()).isEqualTo(high);
        assertThat(json.readTree(audit.get(1)).path("priorityItemIdAfter").isNull()).isTrue();
    }

    private void assertRetiredPriorityRetention() throws Exception {
        jdbc.sql("UPDATE t_issue SET priority_item_id=:priority WHERE id=:id")
                .param("priority", DISABLED_PRIORITY).param("id", AT_THRESHOLD).update();
        var unchanged = priorityPatch(AT_THRESHOLD, priorityPayload("2", Long.toString(DISABLED_PRIORITY)), readerToken, 200);
        assertThat(unchanged.path("version").asText()).isEqualTo("2");
        assertThat(unchanged.path("priorityLabel").asText()).isEqualTo("停用验收优先级");
    }

    private String dictionaryPriority(String code) {
        return priorityId("ISSUE_PRIORITY", code);
    }

    private String priorityId(String dictionary, String code) {
        return jdbc.sql("""
                SELECT i.id FROM t_dictionary_item i JOIN t_dictionary d ON d.id=i.dictionary_id
                WHERE d.dict_code=:dictionary AND i.item_code=:code
                """).param("dictionary", dictionary).param("code", code).query(String.class).single();
    }

    private String priorityLabel(String dictionary) {
        return jdbc.sql("SELECT label FROM t_dictionary_item WHERE id=:id")
                .param("id", Long.parseLong(priorityId(dictionary, "HIGH"))).query(String.class).single();
    }

    private JsonNode priorityPayload(String version, String priority) {
        return json.createObjectNode().put("version", version).put("priorityItemId", priority);
    }

    private JsonNode issueDetail(long id, String token) throws Exception {
        return send(base("/api/issues/" + id).header("Authorization", "Bearer " + token).GET().build(), 200);
    }

    private JsonNode priorityPatch(long id, JsonNode payload, String token, int status) throws Exception {
        var request = base("/api/issues/" + id + "/priority")
                .header("Authorization", "Bearer " + token).header("Content-Type", "application/json")
                .method("PATCH", HttpRequest.BodyPublishers.ofByteArray(json.writeValueAsBytes(payload))).build();
        return send(request, status);
    }

    private void assertCurrentOwner(JsonNode owner, String code, int open, int overdue) {
        assertThat(owner.path("displayName").asText()).isEqualTo(code == null ? "未分派" : "同名验收工程师");
        assertThat(owner.path("userNo").asText(null)).isEqualTo(code);
        assertThat(owner.path("openCount").asInt()).isEqualTo(open);
        assertThat(owner.path("overdueCount").asInt()).isEqualTo(overdue);
    }

    private void assertPeriods(JsonNode periods) {
        assertThat(periods.path("month").path("total").asInt()).isEqualTo(9);
        assertThat(periods.path("year").path("total").asInt()).isEqualTo(10);
        var month = periods.path("month").path("byOwner");
        assertCompleted(find(month, "userId", ALICE), 1, 1);
        assertCompleted(find(month, "userId", BOB), 2, 3);
        assertCompleted(find(month, "userId", RETIRED), 0, 1);
        assertCompleted(unassigned(month), 1, 2);
        assertCompleted(unassigned(periods.path("year").path("byOwner")), 1, 3);
    }

    private void assertCompleted(JsonNode row, int completed, int incomplete) {
        assertThat(row.path("completedCount").asInt(-1)).isEqualTo(completed);
        assertThat(row.path("incompleteCount").asInt(-1)).isEqualTo(incomplete);
    }

    private JsonNode unassigned(JsonNode rows) {
        return StreamSupport.stream(rows.spliterator(), false)
                .filter(row -> row.path("userId").isNull()).findFirst().orElseThrow();
    }

    private void assertDaily(JsonNode points) {
        int[] expected = {0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,1,2,2,1,0,1,2,3,3,3,3,3,4};
        assertThat(points).hasSize(expected.length);
        for (int i = 0; i < expected.length; i++) {
            var point = points.get(i);
            var day = DAY.minusDays(29L - i);
            assertThat(point.path("date").asText()).isEqualTo(day.toString());
            assertThat(point.path("overdue").asInt()).as(day.toString()).isEqualTo(expected[i]);
        }
    }

    private void assertOwner(JsonNode summary, Long id, String code, int overdue, int superOverdue) {
        var row = StreamSupport.stream(summary.path("byOwner").spliterator(), false)
                .filter(owner -> id == null ? owner.path("ownerId").isNull()
                        : owner.path("ownerId").isTextual() && owner.path("ownerId").asText().equals(id.toString()))
                .findFirst().orElseThrow();
        assertThat(row.path("displayName").asText()).isEqualTo(id == null ? "未分派" : "同名验收工程师");
        assertThat(row.path("userNo").asText(null)).isEqualTo(code);
        assertThat(row.path("overdue").asInt()).isEqualTo(overdue);
        assertThat(row.path("superOverdue").asInt()).isEqualTo(superOverdue);
    }

    private void assertOwnerCounts(JsonNode summary, long id, int completed, int unresolved, int open) {
        var row = find(summary.path("byOwner"), "ownerId", id);
        assertThat(row.path("monthCompleted").asInt(-1)).isEqualTo(completed);
        assertThat(row.path("unresolvedCount").asInt(-1)).isEqualTo(unresolved);
        assertThat(row.path("openCount").asInt(-1)).isEqualTo(open);
    }

    private void assertSeries(JsonNode summary, List<String> keys, int... counts) {
        var series = summary.path("dailySeries");
        assertThat(strings(series, "key")).containsExactlyElementsOf(keys);
        assertThat(summary.path("daily")).isEqualTo(series.get(0).path("points"));
        for (int index = 0; index < counts.length; index++) {
            var points = series.get(index).path("points");
            assertThat(points).hasSize(30);
            assertThat(points.get(29).path("overdue").asInt(-1)).isEqualTo(counts[index]);
        }
    }

    private void assertMonth(JsonNode row, String month, int count, String previous, int previousCount) {
        assertThat(row.path("month").asText()).isEqualTo(month);
        assertThat(row.path("count").asInt()).isEqualTo(count);
        assertThat(row.path("previousMonth").asText()).isEqualTo(previous);
        assertThat(row.path("previousCount").asInt()).isEqualTo(previousCount);
    }

    private void assertError(String resource, String query, String token, int status, String code) throws Exception {
        var data = get(resource, query, token, status);
        assertThat(data.path("errorCode").asText()).isEqualTo(code);
        assertThat(data.path("requestId").asText()).isNotBlank();
    }

    private static JsonNode find(JsonNode rows, String field, long value) {
        return StreamSupport.stream(rows.spliterator(), false)
                .filter(row -> row.path(field).asText().equals(Long.toString(value))).findFirst().orElseThrow();
    }

    private static List<String> strings(JsonNode rows, String field) {
        return StreamSupport.stream(rows.spliterator(), false).map(row -> row.path(field).asText()).toList();
    }

    private JsonNode get(String resource, String query, String token, int status) throws Exception {
        var request = base("/api/cockpit/" + resource + query).header("Authorization", "Bearer " + token).GET().build();
        return send(request, status);
    }

    private JsonNode workbenchIssues(String query, String token, int status) throws Exception {
        var request = base("/api/workbench/issues" + query).header("Authorization", "Bearer " + token).GET().build();
        return send(request, status);
    }

    private String login(String userNo) throws Exception {
        var input = json.writeValueAsBytes(Map.of("userNo", userNo, "password", password));
        var request = base("/api/auth/login").header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofByteArray(input)).build();
        return send(request, 200).path("accessToken").asText();
    }

    private HttpRequest.Builder base(String path) {
        return HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path)).timeout(Duration.ofSeconds(15));
    }

    private JsonNode send(HttpRequest request, int status) throws Exception {
        var response = client.send(request, HttpResponse.BodyHandlers.ofByteArray());
        var body = json.readTree(response.body());
        assertThat(response.statusCode()).as(request.uri().getPath() + " " + body.path("message").asText()).isEqualTo(status);
        return body.path("data");
    }

    private void user(long id, String code, boolean admin, String hash) {
        assertThat(jdbc.sql("""
                INSERT INTO t_user (id,user_no,display_name,department_id,password_hash,status,is_system_admin,
                                    create_time,update_time)
                SELECT :id,:code,'同名验收工程师',id,:hash,'ACTIVE',:admin,UTC_TIMESTAMP(3),UTC_TIMESTAMP(3)
                FROM t_department WHERE dept_no='ROOT'
                """).param("id", id).param("code", code).param("hash", hash).param("admin", admin).update()).isOne();
    }

    private void retireUser() {
        user(RETIRED, "CK-RETIRED", false, null);
        jdbc.sql("UPDATE t_user SET status='DISABLED' WHERE id=:id").param("id", RETIRED).update();
    }

    private void addCompletionFixtures() {
        LocalDate january = DAY.minusMonths(1);
        LocalDate monthStart = DAY.withDayOfMonth(1);
        issue(991171L, "CLOSED", january, null, DAY, DAY.plusDays(1), null, null);
        issue(991172L, "RESOLVED", january, DAY.plusDays(7), null, null, null, null);
        issue(991173L, "CLOSED", january, null, january, DAY, null, null);
        issue(991174L, "CLOSED", january, null, null, DAY, null, null);
        issue(991175L, "IN_PROGRESS", january, null, DAY, null, null, null);
        issue(991176L, "CLOSED", january, null, DAY.plusDays(1), DAY, null, null);
        jdbc.sql("""
                UPDATE t_issue SET resolved_on=CASE id WHEN 991171 THEN :january ELSE :monthStart END
                WHERE id IN (991171,991172,991173)
                """).param("january", january).param("monthStart", monthStart).update();
        for (long id = 991171L; id <= 991176L; id++) participant(id, RETIRED, "OWNER");
    }

    private void removeCompletionFixtures() {
        jdbc.sql("DELETE FROM t_issue_participant WHERE issue_id BETWEEN 991171 AND 991176").update();
        jdbc.sql("DELETE FROM t_issue WHERE id BETWEEN 991171 AND 991176").update();
        jdbc.sql("DELETE FROM t_user WHERE id=:id").param("id", RETIRED).update();
    }

    private void projects() {
        for (long id : List.of(RD, RD_RISK, EMPTY)) {
            jdbc.sql("""
                    INSERT INTO t_rd_project (id,project_no,name,project_type,development_type,project_size,
                                              status,create_time,update_time)
                    VALUES (:id,CONCAT('CK-',:id),'研发验收','SOFTWARE','ITERATION','SMALL',
                            'IN_PROGRESS',UTC_TIMESTAMP(3),UTC_TIMESTAMP(3))
                    """).param("id", id).update();
        }
        assertThat(jdbc.sql("""
                INSERT INTO t_integration_project (id,project_no,name,customer_type_item_id,project_type,
                                                   status,accepted_on,create_time,update_time)
                SELECT :id,'CK-INTEGRATION','集成验收',i.id,'OTHER','ACCEPTED',
                       '2028-01-01',UTC_TIMESTAMP(3),UTC_TIMESTAMP(3)
                FROM t_dictionary_item i JOIN t_dictionary d ON d.id=i.dictionary_id
                WHERE d.dict_code='CUSTOMER_TYPE' AND i.item_code='OA_UNCLASSIFIED'
                """).param("id", INTEGRATION).update()).isOne();
    }

    private void workItems() {
        jdbc.sql("""
                INSERT INTO t_rd_task(id,project_id,task_no,name,status,planned_end_date,create_time,update_time)
                VALUES (991131,:project,'CK-RD-OD','研发逾期','IN_PROGRESS',:yesterday,UTC_TIMESTAMP(3),UTC_TIMESTAMP(3)),
                       (991132,:project,'CK-RD-TODAY','研发本周','IN_PROGRESS',:today,UTC_TIMESTAMP(3),UTC_TIMESTAMP(3))
                """).param("project", RD_RISK).param("yesterday", DAY.minusDays(1)).param("today", DAY).update();
        jdbc.sql("""
                INSERT INTO t_integration_task(id,project_id,task_no,name,status,planned_end_date,create_time,update_time)
                VALUES (991133,:project,'CK-IT-OD','交付逾期','IN_PROGRESS',:yesterday,UTC_TIMESTAMP(3),UTC_TIMESTAMP(3))
                """).param("project", INTEGRATION).param("yesterday", DAY.minusDays(1)).update();
        jdbc.sql("""
                INSERT INTO t_product(id,product_no,name,status,create_time,update_time)
                VALUES (991134,'CK-HW','质保验收','ACTIVE',UTC_TIMESTAMP(3),UTC_TIMESTAMP(3))
                """).update();
        jdbc.sql("""
                INSERT INTO t_device_model(id,product_id,name,model_no,status,create_time,update_time)
                VALUES (991135,991134,'质保验收','CK-MODEL','ON_SALE',UTC_TIMESTAMP(3),UTC_TIMESTAMP(3))
                """).update();
        jdbc.sql("""
                INSERT INTO t_installed_device(id,project_id,device_model_id,name,status,warranty_expires_on,
                                               create_time,update_time)
                VALUES (991136,:project,991135,'质保验收','ACTIVE',:expiry,UTC_TIMESTAMP(3),UTC_TIMESTAMP(3))
                """).param("project", INTEGRATION).param("expiry", DAY.plusDays(5)).update();
    }

    private void issues() {
        LocalDate proposed = DAY.minusDays(25);
        issue(YESTERDAY, "IN_PROGRESS", proposed, DAY.minusDays(1), null, null, RD, INTEGRATION);
        issue(AT_THRESHOLD, "RESOLVED", proposed, DAY.minusDays(7), null, null, RD, null);
        issue(ABOVE_THRESHOLD, "UNASSIGNED", proposed, DAY.minusDays(8), null, null, null, null);
        issue(991144, "IN_PROGRESS", proposed, DAY, null, null, null, INTEGRATION);
        issue(991145, "UNASSIGNED", proposed, null, null, null, null, null);
        issue(991146, "CLOSED", proposed, DAY.minusDays(13), DAY.minusDays(9), DAY.minusDays(5), null, INTEGRATION);
        issue(991147, "CLOSED", proposed, DAY.minusDays(12), null, DAY.minusDays(8), null, INTEGRATION);
        issue(991148, "CLOSED", proposed, DAY.minusDays(25), null, null, null, null);
        issue(LATE_APPLICATION, "IN_PROGRESS", DAY.minusDays(5), DAY.minusDays(20), null, null, RD, null);
        participant(YESTERDAY, ALICE, "OWNER");
        participant(YESTERDAY, BOB, "OWNER");
        participant(AT_THRESHOLD, ALICE, "OWNER");
        participant(ABOVE_THRESHOLD, BOB, "REVIEWER");
        for (long id : List.of(991144L, 991146L, 991147L)) participant(id, BOB, "OWNER");
        participant(LATE_APPLICATION, ALICE, "OWNER");
        jdbc.sql("UPDATE t_issue_participant SET user_id=:bob WHERE issue_id=:id AND role='OWNER'")
                .param("bob", BOB).param("id", LATE_APPLICATION).update();
        var monthly = List.of("2028-01-31", "2027-01-31", "2027-02-28", "2027-03-15", "2027-03-16",
                "2028-03-15", "2028-03-16");
        for (int i = 0; i < monthly.size(); i++) {
            issue(991151L + i, "UNASSIGNED", LocalDate.parse(monthly.get(i)), null, null, null, null, null);
        }
        jdbc.sql("""
                UPDATE t_issue SET required_completion_date=CASE
                    WHEN id=:superOverdue THEN :future WHEN id=:overdue THEN NULL ELSE :past END
                WHERE id IN (:superOverdue,:overdue,991144,991145)
                """).param("superOverdue", ABOVE_THRESHOLD).param("overdue", YESTERDAY)
                .param("future", DAY.plusDays(5)).param("past", DAY.minusDays(18)).update();
    }

    private void issue(long id, String status, LocalDate proposed, LocalDate due, LocalDate actual, LocalDate closed,
                       Long rd, Long integration) {
        jdbc.sql("""
                INSERT INTO t_issue (id,issue_no,title,type,status,proposed_by,proposed_on,problem_html,
                                     required_completion_date,expected_completion_date,actual_completion_date,closed_on,rd_project_id,
                                     integration_project_id,create_time,update_time)
                VALUES (:id,CONCAT('CK-',:id),'工单验收','BUG',:status,:actor,:proposed,'<p>样本</p>',
                        :due,:due,:actual,:closed,:rd,:integration,UTC_TIMESTAMP(3),UTC_TIMESTAMP(3))
                """).param("id", id).param("status", status).param("actor", ALICE).param("proposed", proposed)
                .param("due", due).param("actual", actual).param("closed", closed).param("rd", rd)
                .param("integration", integration).update();
    }

    private void participant(long issue, long user, String role) {
        jdbc.sql("""
                INSERT INTO t_issue_participant(issue_id,user_id,role,create_time)
                VALUES (:issue,:user,:role,UTC_TIMESTAMP(3))
                """).param("issue", issue).param("user", user).param("role", role).update();
    }

    @AfterAll
    void removeFixtures() {
        if (!fixtureCreated) return;
        jdbc.sql("DELETE FROM t_issue_participant WHERE issue_id BETWEEN 991141 AND 991157").update();
        jdbc.sql("DELETE FROM t_issue WHERE id BETWEEN 991141 AND 991157").update();
        jdbc.sql("DELETE FROM t_installed_device WHERE id=991136").update();
        jdbc.sql("DELETE FROM t_device_model WHERE id=991135").update();
        jdbc.sql("DELETE FROM t_product WHERE id=991134").update();
        jdbc.sql("DELETE FROM t_integration_task WHERE id=991133").update();
        jdbc.sql("DELETE FROM t_rd_task WHERE id IN (991131,991132)").update();
        jdbc.sql("DELETE FROM t_integration_project WHERE id=991123").update();
        jdbc.sql("DELETE FROM t_rd_project WHERE id IN (991121,991122,991124)").update();
        jdbc.sql("DELETE FROM t_operation_log WHERE actor_id IN (991101,991102)").update();
        jdbc.sql("DELETE FROM t_user WHERE id IN (991101,991102)").update();
    }

    @TestConfiguration
    static class ClockConfiguration {
        @Bean @Primary FixedBusinessClock cockpitTestClock() { return new FixedBusinessClock(); }
        @Bean @Primary ObjectScopePolicy cockpitTestScope() { return new TestScope(); }
    }

    static class TestScope implements ObjectScopePolicy {
        @Override public boolean mayRead(CurrentUser actor, ObjectKey target) {
            return actor != null && (actor.id() != BOB || target.targetType() != TargetType.ISSUE
                    || target.targetId() != LATE_APPLICATION);
        }

        @Override public SqlScope scope(CurrentUser actor, TargetType type, String alias) {
            if (actor == null) return new SqlScope("1=0", Map.of());
            if (actor.id() != BOB || type != TargetType.ISSUE) return new SqlScope("1=1", Map.of());
            return new SqlScope(alias + ".id<>:hiddenIssue", Map.of("hiddenIssue", LATE_APPLICATION));
        }
    }

    static class FixedBusinessClock extends BusinessClock {
        volatile LocalDate day = DAY;

        @Override public Instant now() {
            return day.atTime(0, 5).atZone(BUSINESS_ZONE).toInstant();
        }
    }
}
