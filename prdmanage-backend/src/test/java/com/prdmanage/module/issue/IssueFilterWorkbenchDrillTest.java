package com.prdmanage.module.issue;

import static com.prdmanage.module.issue.IssueTypes.Status;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.prdmanage.common.ApiException;
import com.prdmanage.common.CurrentUser;
import com.prdmanage.module.access.ObjectAccessService;
import com.prdmanage.module.access.ObjectScopePolicy.SqlScope;
import com.prdmanage.module.access.TargetType;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

class IssueFilterWorkbenchDrillTest {
    private static final LocalDate BUSINESS_DATE = LocalDate.of(2026, 11, 29);
    private static final List<Status> OPEN_STATUSES = List.of(Status.UNASSIGNED, Status.IN_PROGRESS, Status.RESOLVED);
    private final CurrentUser actor = new CurrentUser(7, "U007", "测试用户", false);
    private final ObjectAccessService access = new ObjectAccessService(null, null, null) {
        @Override
        public SqlScope scope(CurrentUser actor, TargetType type, String tableAlias) {
            assertThat(type).isEqualTo(TargetType.ISSUE);
            return new SqlScope(tableAlias + ".proposed_by=:visibleUser", Map.of("visibleUser", actor.id()));
        }
    };
    private final ObjectMapper json = new ObjectMapper();

    @Test
    void unassignedGroupExcludesOnlyIssuesWithAnOwner() {
        var query = filter(null, true, false).query(actor, access, BUSINESS_DATE, 7);

        assertThat(query.where()).contains("(i.proposed_by=:visibleUser)", "i.status IN (:statuses)",
                "NOT EXISTS (SELECT 1 FROM t_issue_participant p WHERE p.issue_id=i.id AND p.role='OWNER')");
        assertThat(query.params()).containsEntry("visibleUser", actor.id())
                .containsEntry("statuses", List.of("UNASSIGNED", "IN_PROGRESS", "RESOLVED"))
                .doesNotContainKeys("owner", "businessDate");
    }

    @Test
    void overdueOwnerGroupUsesTheStrictBusinessDateBoundaryAndExcludesClosedIssues() {
        var query = filter(37L, false, true).query(actor, access, BUSINESS_DATE, 7);

        assertThat(query.where()).contains("p.role='OWNER'", "p.user_id=:owner",
                "i.status<>'CLOSED' AND i.expected_completion_date<:businessDate");
        assertThat(query.params()).containsEntry("owner", 37L).containsEntry("businessDate", BUSINESS_DATE);
    }

    @Test
    void rejectsARequestForBothASpecificOwnerAndTheUnassignedGroup() {
        assertThatThrownBy(() -> filter(37L, true, false)).isInstanceOfSatisfying(ApiException.class,
                error -> assertInvalid(error, "unassignedOwner", "无责任人筛选不能与指定责任人同时使用"));
    }

    @Test
    void exportUsesTheSameQueryAsTheListForAnOverdueUnassignedGroup() throws Exception {
        var exported = IssueFilter.fromExport(json.readTree("""
                {"status":["UNASSIGNED","IN_PROGRESS","RESOLVED"],"unassignedOwner":true,"overdue":true}
                """));
        var listed = filter(null, true, true);

        assertThat(exported.query(actor, access, BUSINESS_DATE, 7)).isEqualTo(listed.query(actor, access, BUSINESS_DATE, 7));
        assertThat(IssueFilter.fromExport(json.createObjectNode()).query(actor, access, BUSINESS_DATE, 7).where())
                .doesNotContain("t_issue_participant", "businessDate");
    }

    @Test
    void rejectsNonBooleanExportFilterValues() {
        assertThatThrownBy(() -> IssueFilter.fromExport(json.createObjectNode().put("unassignedOwner", "true")))
                .isInstanceOfSatisfying(ApiException.class,
                        error -> assertInvalid(error, "unassignedOwner", "请提供布尔筛选值"));
        assertThatThrownBy(() -> IssueFilter.fromExport(json.createObjectNode().put("overdue", 1)))
                .isInstanceOfSatisfying(ApiException.class,
                        error -> assertInvalid(error, "overdue", "请提供布尔筛选值"));
    }

    private static IssueFilter filter(Long ownerId, boolean unassignedOwner, boolean overdue) {
        return new IssueFilter(null, null, OPEN_STATUSES, null, null, null, null, null, null, null,
                null, ownerId, unassignedOwner, overdue, null, false, null, null, null, false, null, null);
    }

    private static void assertInvalid(ApiException error, String field, String message) {
        assertThat(error.status()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
        assertThat(error.errorCode()).isEqualTo("VALIDATION_FAILED");
        assertThat(error.details().get("fieldErrors")).isEqualTo(Map.of(field, message));
    }
}
