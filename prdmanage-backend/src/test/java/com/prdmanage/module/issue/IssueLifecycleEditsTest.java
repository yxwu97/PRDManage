package com.prdmanage.module.issue;

import static com.prdmanage.module.issue.IssueTypes.Status.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.exc.InvalidFormatException;
import com.prdmanage.common.ApiException;
import com.prdmanage.module.issue.IssueMapper.Stored;
import com.prdmanage.module.issue.IssueTypes.Detail;
import com.prdmanage.module.issue.IssueTypes.Status;
import com.prdmanage.module.issue.IssueTypes.Summary;
import com.prdmanage.module.issue.IssueTypes.TransitionRequest;
import com.prdmanage.module.issue.IssueTypes.Type;
import com.prdmanage.module.issue.IssueTypes.Update;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

class IssueLifecycleEditsTest {
    private static final LocalDate ACTUAL = LocalDate.of(2028, 2, 28);
    private static final LocalDate BUSINESS = ACTUAL.plusDays(1);
    private static final LocalDateTime NOW = ACTUAL.atTime(16, 5);
    private static final LocalDateTime PREVIOUS = NOW.minusDays(2);
    private static final long ACTOR = 42L;
    private final ObjectMapper json = new ObjectMapper();
    private final IssueRules rules = new IssueRules(null);

    @Test
    void skipsResolutionAndAssignmentWhenClosingAnUnassignedIssue() {
        var before = stored(UNASSIGNED, false, false);
        var closed = edit(before, CLOSED, false);
        assertThat(closed.assignment().by()).isNull();
        assertThat(closed.assignment().at()).isNull();
        assertThat(closed.resolution().by()).isNull();
        assertThat(closed.closure().by()).isEqualTo(ACTOR);
        assertThat(closed.closure().on()).isEqualTo(BUSINESS);
        assertThat(closed.actualCompletionDate()).isEqualTo(ACTUAL);
        assertThat(closed.audit(before).path("statusBefore").asText()).isEqualTo("UNASSIGNED");
        assertThat(closed.audit(before).path("statusAfter").asText()).isEqualTo("CLOSED");
        assertThat(closed.audit(before).path("actualCompletionDateAfter").asText()).isEqualTo(ACTUAL.toString());
    }

    @Test
    void createsMissingResolutionOnlyWhenMovingClosedIssueToResolved() {
        var skipped = edit(stored(CLOSED, false, false), RESOLVED, false);
        assertThat(skipped.resolution()).isEqualTo(new IssueLifecycleEdits.Resolution(ACTOR, BUSINESS, NOW));
        assertThat(skipped.closure().by()).isNull();
        var completed = edit(stored(CLOSED, true, true), RESOLVED, false);
        assertThat(completed.resolution()).isEqualTo(new IssueLifecycleEdits.Resolution(12L, ACTUAL, PREVIOUS));
        assertThat(completed.assignment().by()).isEqualTo(11L);
    }

    @Test
    void reopensWithCurrentOrNewAssignmentAndClearsOldEnactors() {
        var before = stored(CLOSED, true, true);
        var reopened = edit(before, IN_PROGRESS, false);
        assertThat(reopened.assignment()).isEqualTo(new IssueLifecycleEdits.Assignment(11L, PREVIOUS));
        assertThat(reopened.actualCompletionDate()).isNull();
        assertThat(reopened.resolution().by()).isNull();
        assertThat(reopened.closure().by()).isNull();
        assertThat(edit(before, IN_PROGRESS, true).assignment())
                .isEqualTo(new IssueLifecycleEdits.Assignment(ACTOR, NOW));
        assertThat(edit(before, UNASSIGNED, true).assignment())
                .isEqualTo(new IssueLifecycleEdits.Assignment(null, null));
    }

    @Test
    void dateOnlyEditRetainsEnactorsAndDistinguishesOmissionFromNull() throws Exception {
        var before = stored(CLOSED, true, true);
        assertThat(date(request("{\"version\":\"0\"}"))).isEqualTo(ACTUAL);
        assertThat(date(request("{\"version\":\"0\",\"actualCompletionDate\":null}"))).isNull();
        assertThatThrownBy(() -> date(request("{\"version\":\"0\",\"actualCompletionDate\":\"2027-02-29\"}")))
                .isInstanceOf(ApiException.class);
        var edit = IssueLifecycleEdits.change(before, CLOSED, null, false, ACTOR, BUSINESS, NOW);
        assertThat(edit.assignment().by()).isEqualTo(11L);
        assertThat(edit.resolution().by()).isEqualTo(12L);
        assertThat(edit.closure().by()).isEqualTo(13L);
        assertThat(edit.statusChanged(before)).isFalse();
        assertThat(edit.audit(before).path("actualCompletionDateAfter").isNull()).isTrue();
    }

    @Test
    void defaultsToBusinessDateWhenClosingOrReclosingAnOpenIssue() throws Exception {
        var newIssue = stored(UNASSIGNED, false, false);
        var reopened = stored(IN_PROGRESS, true, false, 13L, ACTUAL.minusDays(2));
        var omitted = request("{\"version\":\"0\"}");
        var explicit = request("{\"version\":\"0\",\"closedOn\":\"2028-02-28\"}");
        assertThat(editClosure(newIssue, CLOSED, omitted).closure())
                .isEqualTo(new IssueLifecycleEdits.Closure(ACTOR, BUSINESS));
        assertThat(editClosure(reopened, CLOSED, omitted).closure())
                .isEqualTo(new IssueLifecycleEdits.Closure(ACTOR, BUSINESS));
        assertThat(editClosure(reopened, CLOSED, explicit).closure())
                .isEqualTo(new IssueLifecycleEdits.Closure(13L, ACTUAL));
        assertThat(editClosure(newIssue, CLOSED, explicit).closure())
                .isEqualTo(new IssueLifecycleEdits.Closure(ACTOR, ACTUAL));
    }

    @Test
    void editsOrClearsClosedDateAndAuditsOnlyDateChanges() throws Exception {
        var closed = stored(CLOSED, true, true);
        var unchanged = editClosure(closed, CLOSED, request("{\"version\":\"0\"}"));
        assertThat(unchanged.closure()).isEqualTo(new IssueLifecycleEdits.Closure(13L, ACTUAL));
        assertThat(unchanged.audit(closed)).isNull();
        var moved = editClosure(closed, CLOSED, request("{\"version\":\"0\",\"closedOn\":\"2028-02-29\"}"));
        assertThat(moved.closure()).isEqualTo(new IssueLifecycleEdits.Closure(13L, BUSINESS));
        assertThat(moved.audit(closed).path("closedOnBefore").asText()).isEqualTo(ACTUAL.toString());
        assertThat(moved.audit(closed).path("closedOnAfter").asText()).isEqualTo(BUSINESS.toString());
        for (var clear : List.of("null", "\"\"")) {
            var cleared = editClosure(closed, CLOSED, request("{\"version\":\"0\",\"closedOn\":" + clear + "}"));
            assertThat(cleared.closure()).isEqualTo(new IssueLifecycleEdits.Closure(13L, null));
            assertThat(cleared.audit(closed).path("closedOnBefore").asText()).isEqualTo(ACTUAL.toString());
            assertThat(cleared.audit(closed).path("closedOnAfter").isNull()).isTrue();
        }
        var noCloser = stored(CLOSED, true, true, null, null);
        assertThat(editClosure(noCloser, CLOSED, request("{\"version\":\"0\",\"closedOn\":null}")).closure())
                .isEqualTo(new IssueLifecycleEdits.Closure(ACTOR, null));
    }

    @Test
    void clearsClosureWhenTargetIsOpenAndRejectsNonemptyDatesForIt() throws Exception {
        var closed = stored(CLOSED, true, true);
        var openWithHistory = stored(IN_PROGRESS, true, false, 13L, ACTUAL);
        var omitted = request("{\"version\":\"0\"}");
        for (var target : List.of(RESOLVED, IN_PROGRESS, UNASSIGNED)) {
            var cleared = editClosure(closed, target, omitted);
            assertThat(cleared.closure()).isEqualTo(new IssueLifecycleEdits.Closure(null, null));
            assertThat(cleared.audit(closed).path("closedOnAfter").isNull()).isTrue();
        }
        assertThat(editClosure(openWithHistory, IN_PROGRESS, omitted).closure())
                .isEqualTo(new IssueLifecycleEdits.Closure(null, null));
        var specified = request("{\"version\":\"0\",\"closedOn\":\"2028-02-29\"}");
        assertThatThrownBy(() -> editClosure(closed, IN_PROGRESS, specified)).isInstanceOfSatisfying(
                ApiException.class, error -> {
                    assertThat(error.status()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
                    assertThat(error.errorCode()).isEqualTo("VALIDATION_FAILED");
                    assertThat(error.details().get("fieldErrors"))
                            .isEqualTo(Map.of("closedOn", "仅已关闭工单可设置关闭日期"));
                });
        var invalid = request("{\"version\":\"0\",\"closedOn\":\"2027-02-29\"}");
        assertThatThrownBy(() -> editClosure(closed, CLOSED, invalid)).isInstanceOf(ApiException.class)
                .hasMessageContaining("请输入有效日期");
    }

    @Test
    void serializesEachDateOnceInUnwrappedIssueDetail() throws Exception {
        var summary = new Summary(1L, "ISSUE-1", "工单", Type.REQUIREMENT, CLOSED,
                null, null, null, null, null, null, null, null, null,
                null, null, null, null, null, null, null, null, null, null, null,
                10L, "提报人", ACTUAL.minusDays(10), null, null, ACTUAL, BUSINESS, null, NOW, 0L, List.of(), true);
        var detail = new Detail(summary.withOwners(List.of()), "<p>工单</p>", null, null,
                null, null, null, null, null, null, null, null, 13L, "关闭人",
                List.of(), List.of(), List.of(), null, null, null, null);
        var strictJson = new ObjectMapper().findAndRegisterModules()
                .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS)
                .enable(JsonParser.Feature.STRICT_DUPLICATE_DETECTION);
        var result = strictJson.readTree(strictJson.writeValueAsString(detail));
        assertThat(result.path("hasOaSource").booleanValue()).isTrue();
        assertThat(result.path("actualCompletionDate").asText()).isEqualTo(ACTUAL.toString());
        assertThat(result.path("closedOn").asText()).isEqualTo(BUSINESS.toString());
        assertThat(detail.actualCompletionDate()).isEqualTo(ACTUAL);
        assertThat(detail.closedOn()).isEqualTo(BUSINESS);
    }

    @Test
    void rejectsProtectedTerminalFieldsAndRejectsManualActionsInTransitionRequest() throws Exception {
        var before = stored(CLOSED, true, true);
        var changedTitle = request("{\"version\":\"0\",\"title\":\"不允许更改\"}");
        assertThatThrownBy(() -> rules.requireEditable(before, changedTitle))
                .isInstanceOf(ApiException.class).hasMessageContaining("仅可修改状态、实际完成日期和关闭日期");
        assertThat(rules.requireEditable(before, request("{\"version\":\"0\",\"closedOn\":null}"))).isEqualTo(CLOSED);
        var changedOtherRole = request("""
                {"version":"0","status":"IN_PROGRESS","participants":[{"role":"ASSISTANT","userId":"11"}]}
                """);
        assertThatThrownBy(() -> rules.requireEditable(before, changedOtherRole))
                .isInstanceOf(ApiException.class).hasMessageContaining("设置责任人");
        var cleared = request("{\"version\":\"0\",\"status\":null}");
        assertThatThrownBy(() -> rules.requireEditable(before, cleared))
                .isInstanceOf(ApiException.class).hasMessageContaining("有效的工单状态");
        assertThatThrownBy(() -> json.readValue("""
                {"version":"0","action":"EDIT_STATUS"}
                """, TransitionRequest.class)).isInstanceOf(InvalidFormatException.class);
    }

    private Update request(String input) throws Exception {
        return json.readValue(input, Update.class);
    }

    private static LocalDate date(Update input) {
        return IssueRules.businessDate(input.actualCompletionDate(), ACTUAL, "actualCompletionDate", false);
    }

    private static IssueLifecycleEdits edit(Stored before, Status target, boolean ownersChanged) {
        return IssueLifecycleEdits.change(before, target, ACTUAL, ownersChanged, ACTOR, BUSINESS, NOW);
    }

    private static IssueLifecycleEdits editClosure(Stored before, Status target, Update input) {
        var date = IssueRules.closedDate(input.closedOn(), target);
        var closure = IssueLifecycleEdits.editClosure(before, target, IssueChecks.present(input.closedOn()),
                date, ACTOR, BUSINESS);
        return IssueLifecycleEdits.change(before, target, ACTUAL, false, ACTOR, BUSINESS, NOW, closure);
    }

    private static Stored stored(Status status, boolean assigned, boolean resolved) {
        return stored(status, assigned, resolved, status == CLOSED ? 13L : null, status == CLOSED ? ACTUAL : null);
    }

    private static Stored stored(Status status, boolean assigned, boolean resolved, Long closedBy, LocalDate closedOn) {
        return new Stored(1L, "ISSUE-1", "工单", Type.REQUIREMENT, status, null, null, null, null, null,
                null, null, null, null, null, 10L, ACTUAL,
                assigned ? 11L : null, assigned ? PREVIOUS : null,
                resolved ? 12L : null, resolved ? ACTUAL : null, resolved ? PREVIOUS : null,
                closedBy, closedOn, "<p>工单</p>", null, null, null,
                null, null, null, null, null, null, status == UNASSIGNED ? null : ACTUAL, false, 0L);
    }
}
