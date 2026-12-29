package com.prdmanage.module.presales;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.prdmanage.common.ApiException;
import com.prdmanage.common.CurrentUser;
import com.prdmanage.module.access.ObjectAccessService;
import com.prdmanage.module.access.ObjectScopePolicy.SqlScope;
import com.prdmanage.module.access.TargetType;
import com.prdmanage.module.issue.IssueChecks;
import com.prdmanage.module.issue.IssueObjectLinks.Links;
import java.time.LocalDate;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

class PresalesFilterTest {
    private static final LocalDate BUSINESS_DATE = LocalDate.of(2026, 11, 29);
    private final ObjectMapper json = new ObjectMapper();
    private final CurrentUser actor = new CurrentUser(8, "presales-test", "售前测试", false);

    @Test
    void exportsAreScopedEvenWhenTheTypeIsOmitted() {
        assertThat(PresalesFilter.fromExport(null).workflow()).isEqualTo(PresalesTypes.Workflow.SER01);
        assertThat(PresalesFilter.fromExport(json.createObjectNode().put("workflowType", "SER02")).workflow())
                .isEqualTo(PresalesTypes.Workflow.SER02);
        for (String bad : java.util.List.of("", "BSCM04", "UNKNOWN")) {
            assertThatThrownBy(() -> PresalesFilter.fromExport(json.createObjectNode().put("workflowType", bad)))
                    .isInstanceOf(ApiException.class);
        }
    }

    @Test
    void allFiveLinkIdsAllowExplicitEmptyOrZero() throws Exception {
        var body = json.readValue("""
                {"title":"售前测试","requirementHtml":"<p>说明</p>",
                 "rdProjectId":"0","integrationProjectId":"","productId":0,
                 "deviceModelId":null,"softwareProductId":"  ","proposedBy":0}
                """, PresalesTypes.Create.class);
        var draft = new PresalesRules(null).create(actor, body, BUSINESS_DATE);
        assertThat(draft.rdProjectId()).isNull();
        assertThat(draft.links()).isEqualTo(Links.EMPTY);
        assertThat(draft.proposedBy()).isEqualTo(actor.id());
        assertThat(draft.proposedOn()).isEqualTo(BUSINESS_DATE);

        assertThat(IssueChecks.nullableLinkId(null, 37L, "productId")).isEqualTo(37L);
        assertThat(IssueChecks.nullableLinkId(json.readTree("\"37\""), null, "productId")).isEqualTo(37L);
        assertThatThrownBy(() -> IssueChecks.nullableLinkId(json.readTree("37"), null, "productId"))
                .isInstanceOf(ApiException.class);
    }

    @Test
    void exportAppliesTheSameScopeStatusDateAndPendingPredicatesAsTheList() throws Exception {
        var filter = PresalesFilter.fromExport(json.readTree("""
                {"q":"售前%_","status":["UNASSIGNED","IN_PROGRESS"],"oaPending":"CONFLICT",
                 "importanceItemId":"21","urgencyItemId":"22","rdProjectId":"23","integrationProjectId":"24",
                 "productId":"25","deviceModelId":"26","softwareProductId":"27","proposedBy":"28",
                 "proposedFrom":"2026-11-23","proposedTo":"2026-11-29",
                 "unassignedOwner":true,"overdue":true,"unlinked":true,"superOverdue":true,
                 "completedFrom":"2026-11-01","completedTo":"2026-11-29"}
                """));
        var query = filter.query(actor, scopedAccess(), BUSINESS_DATE, 7);

        assertThat(query.where()).contains("s.proposed_by=:accessible", "s.status IN (:statuses)", "oa.pending_conflict",
                "NOT EXISTS (SELECT 1 FROM t_presales_support_participant", "p.role='OWNER'",
                "s.expected_completion_date<:businessDate", "s.rd_project_id IS NULL",
                "s.proposed_on>=:proposedFrom", "s.proposed_on<=:proposedTo",
                "DATEDIFF(:businessDate, s.expected_completion_date)>:superOverdueDays",
                "s.status IN ('RESOLVED','CLOSED')", "COALESCE(s.actual_completion_date,s.resolved_on,s.closed_on)>=:completedFrom",
                "COALESCE(s.actual_completion_date,s.resolved_on,s.closed_on)<=:completedTo");
        assertThat(query.params()).containsEntry("q", "%售前!%!_%").containsEntry("accessible", actor.id())
                .containsEntry("businessDate", BUSINESS_DATE)
                .containsEntry("completedFrom", BUSINESS_DATE.withDayOfMonth(1))
                .containsEntry("completedTo", BUSINESS_DATE).containsEntry("superOverdueDays", 7)
                .containsEntry("importance", 21L).containsEntry("urgency", 22L).containsEntry("project", 23L)
                .containsEntry("integrationId", 24L).containsEntry("product", 25L).containsEntry("model", 26L)
                .containsEntry("software", 27L).containsEntry("proposer", 28L);
    }

    @Test
    void expectedRangeUsesInclusiveBoundariesAndExcludesManualHistory() {
        for (String type : java.util.List.of("SER01", "SER02")) {
            var filters = json.createObjectNode().put("workflowType", type).put("expectedFrom", BUSINESS_DATE.toString());
            var where = PresalesFilter.fromExport(filters).query(actor, scopedAccess(), BUSINESS_DATE, 7).where();
            assertThat(where).contains("s.expected_completion_date>=:expectedFrom", "t_presales_oa_source")
                    .doesNotContain(":expectedTo");
            filters.put("expectedTo", BUSINESS_DATE.toString());
            var both = PresalesFilter.fromExport(filters).query(actor, scopedAccess(), BUSINESS_DATE, 7);
            assertThat(both.params()).containsEntry("expectedFrom", BUSINESS_DATE).containsEntry("expectedTo", BUSINESS_DATE);
            filters.put("expectedTo", BUSINESS_DATE.minusDays(1).toString());
            assertValidation(() -> PresalesFilter.fromExport(filters));
            filters.remove("expectedFrom");
            assertThat(PresalesFilter.fromExport(filters).query(actor, scopedAccess(), BUSINESS_DATE, 7).where())
                    .contains("s.expected_completion_date<=:expectedTo", "t_presales_oa_source").doesNotContain(":expectedFrom");
            assertValidation(() -> PresalesFilter.fromExport(filters.put("expectedTo", "2026-02-30")));
            filters.remove("expectedTo");
            assertThat(PresalesFilter.fromExport(filters.put("overdue", true)).query(actor, scopedAccess(), BUSINESS_DATE, 7).where())
                    .contains("t_presales_oa_source");
        }
    }

    @Test
    void rejectsConflictingOrInvalidFiltersAndSort() {
        assertValidation(() -> PresalesFilter.fromExport(json.readTree("{\"ownerId\":\"4\",\"unassignedOwner\":true}")));
        assertValidation(() -> PresalesFilter.fromExport(json.readTree("{\"overdue\":\"true\"}")));
        assertValidation(() -> PresalesFilter.fromExport(json.readTree("""
                {"proposedFrom":"2026-11-30","proposedTo":"2026-11-29"}
                """)));
        assertValidation(() -> PresalesFilter.fromExport(json.readTree("""
                {"completedFrom":"2026-11-30","completedTo":"2026-11-29"}
                """)));
        assertValidation(() -> PresalesFilter.order("title,irrelevant"));
        assertThat(PresalesFilter.order("supportNo,ASC")).isEqualTo("s.support_no ASC,s.id ASC");
    }

    private ObjectAccessService scopedAccess() {
        return new ObjectAccessService(null, null, null) {
            @Override
            public SqlScope scope(CurrentUser actor, TargetType type, String alias) {
                assertThat(type).isEqualTo(TargetType.PRESALES_SUPPORT);
                return new SqlScope(alias + ".proposed_by=:accessible", Map.of("accessible", actor.id()));
            }
        };
    }

    private static void assertValidation(org.assertj.core.api.ThrowableAssert.ThrowingCallable request) {
        assertThatThrownBy(request).isInstanceOfSatisfying(ApiException.class, error -> {
            assertThat(error.status()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
            assertThat(error.errorCode()).isEqualTo("VALIDATION_FAILED");
        });
    }
}
