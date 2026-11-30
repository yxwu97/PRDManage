package com.prdmanage.module.issue;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.prdmanage.common.ApiException;
import com.prdmanage.common.CurrentUser;
import com.prdmanage.module.access.ObjectAccessService;
import com.prdmanage.module.access.ObjectScopePolicy.SqlScope;
import com.prdmanage.module.access.TargetType;
import java.time.LocalDate;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

class IssueFilterProposedDateTest {
    private static final LocalDate FROM = LocalDate.of(2026, 8, 30);
    private static final LocalDate TO = LocalDate.of(2026, 11, 29);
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
    void appliesOnlyTheProvidedStartDate() {
        var query = filter(FROM, null).query(actor, access, TO, 7);

        assertThat(query.where()).contains("i.proposed_on >= :proposedFrom").doesNotContain(":proposedTo");
        assertThat(query.params()).containsEntry("proposedFrom", FROM).doesNotContainKey("proposedTo");
    }

    @Test
    void appliesOnlyTheProvidedEndDate() {
        var query = filter(null, TO).query(actor, access, TO, 7);

        assertThat(query.where()).contains("i.proposed_on <= :proposedTo").doesNotContain(":proposedFrom");
        assertThat(query.params()).containsEntry("proposedTo", TO).doesNotContainKey("proposedFrom");
    }

    @Test
    void combinesInclusiveBoundariesWithTheExistingAccessScope() {
        var query = filter(FROM, TO).query(actor, access, TO, 7);

        assertThat(query.where()).contains("(i.proposed_by=:visibleUser)",
                "i.proposed_on >= :proposedFrom", "i.proposed_on <= :proposedTo");
        assertThat(query.params()).containsExactlyInAnyOrderEntriesOf(
                Map.of("visibleUser", actor.id(), "proposedFrom", FROM, "proposedTo", TO));
        assertThat(filter(FROM, FROM).query(actor, access, TO, 7).params()).containsEntry("proposedTo", FROM);
    }

    @Test
    void rejectsReversedAndOutOfRangeDates() {
        assertThatThrownBy(() -> filter(TO, FROM)).isInstanceOfSatisfying(ApiException.class,
                error -> assertInvalid(error, "proposedTo", "申请截止日期不能早于起始日期"));
        assertThatThrownBy(() -> filter(LocalDate.of(999, 12, 31), null)).isInstanceOfSatisfying(ApiException.class,
                error -> assertInvalid(error, "proposedFrom", "申请日期年份不能早于 1000"));
    }

    @Test
    void parsesExportAndListDatesWithTheSameRules() throws Exception {
        var exported = IssueFilter.fromExport(json.readTree("""
                {"proposedFrom":"2026-08-30","proposedTo":"2026-11-29"}
                """));
        var listed = filter(IssueFilter.proposedDate("2026-08-30", "proposedFrom"),
                IssueFilter.proposedDate("2026-11-29", "proposedTo"));

        assertThat(exported.query(actor, access, TO, 7)).isEqualTo(listed.query(actor, access, TO, 7));
        assertThat(IssueFilter.fromExport(json.readTree("{\"proposedFrom\":null}")).query(actor, access, TO, 7).params())
                .doesNotContainKeys("proposedFrom", "proposedTo");
    }

    @Test
    void rejectsInvalidDatesForListAndExport() {
        assertThatThrownBy(() -> IssueFilter.proposedDate("2026-2-28", "proposedFrom"))
                .isInstanceOfSatisfying(ApiException.class,
                        error -> assertInvalid(error, "proposedFrom", "请输入有效日期，格式为 YYYY-MM-DD"));
        assertThatThrownBy(() -> IssueFilter.fromExport(json.readTree("{\"proposedTo\":\"2026-02-29\"}")))
                .isInstanceOfSatisfying(ApiException.class,
                        error -> assertInvalid(error, "proposedTo", "请输入有效日期，格式为 YYYY-MM-DD"));
        assertThatThrownBy(() -> IssueFilter.fromExport(json.readTree("{\"proposedTo\":20261129}")))
                .isInstanceOfSatisfying(ApiException.class, error -> assertInvalid(error, "proposedTo", "请提供文本"));
    }

    private static IssueFilter filter(LocalDate from, LocalDate to) {
        return new IssueFilter(null, null, null, null, null, null, null, null, null, null,
                null, null, false, false, null, false, null, from, to, false, null, null);
    }

    private static void assertInvalid(ApiException error, String field, String message) {
        assertThat(error.status()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
        assertThat(error.errorCode()).isEqualTo("VALIDATION_FAILED");
        assertThat(error.details().get("fieldErrors")).isEqualTo(Map.of(field, message));
    }
}
