package com.prdmanage.module.issue;

import static com.prdmanage.module.issue.IssueTypes.Status.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.prdmanage.common.ApiException;
import com.prdmanage.module.issue.IssueMapper.Stored;
import com.prdmanage.module.issue.IssueObjectLinks.Links;
import com.prdmanage.module.issue.IssueTypes.Create;
import com.prdmanage.module.issue.IssueTypes.Status;
import com.prdmanage.module.issue.IssueTypes.Type;
import com.prdmanage.module.issue.IssueTypes.Update;
import com.prdmanage.module.issue.IssueTypes.WorkOrderFields;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class IssueExpectedDateAndOaLifecycleTest {
    private static final LocalDate REQUIRED = LocalDate.parse("2026-11-30");
    private static final LocalDate EXPECTED = LocalDate.parse("2026-12-05");
    private static final LocalDate RESOLVED_ON = LocalDate.parse("2026-11-24");
    private static final LocalDate ARCHIVED_ON = LocalDate.parse("2026-11-26");
    private final ObjectMapper json = new ObjectMapper();
    private final IssueRules rules = new IssueRules(null);

    @Test
    void mapsExpectedDateBeforeRequiredDateAndPreservesBaselineOnInvalidOaInput() {
        var fields = WorkOrderFields.EMPTY.withExpectedCompletionDate(REQUIRED);
        var order = new OaIssueMerge.WorkOrder(fields, fields);
        assertThat(order.merge(dateItem("工程师", EXPECTED.toString()))).isFalse();
        assertThat(order.current().expectedCompletionDate()).isEqualTo(EXPECTED);
        assertThat(order.applied().expectedCompletionDate()).isEqualTo(EXPECTED);
        assertThat(order.merge(dateItem("工程师", "2026-02-30"))).isTrue();
        assertThat(order.merge(item(Map.of("WENTCLGCS", "工程师", "YUJWCRQ", REQUIRED.toString()),
                Map.of("YUJWCRQ", EXPECTED.toString())))).isTrue();
        assertThat(order.current().expectedCompletionDate()).isEqualTo(EXPECTED);
        assertThat(order.merge(dateItem("工程师", " "))).isFalse();
        assertThat(order.current().expectedCompletionDate()).isEqualTo(REQUIRED);
    }

    @Test
    void keepsRequiredDateAndClearsUneditedExpectedDateWhenOaEngineerIsEmpty() {
        var source = dateItem("　 ", EXPECTED.toString());
        var old = WorkOrderFields.EMPTY.withExpectedCompletionDate(REQUIRED);
        for (var baseline : List.of(WorkOrderFields.EMPTY, old)) {
            var order = new OaIssueMerge.WorkOrder(baseline, baseline);
            assertThat(order.merge(source)).isFalse();
            assertThat(order.current().requiredCompletionDate()).isEqualTo(REQUIRED);
            assertThat(order.current().expectedCompletionDate()).isNull();
            assertThat(order.applied().expectedCompletionDate()).isNull();
        }
    }

    @Test
    void realignsManuallyClearedBaselineThenAcceptsDateWhenOaAddsEngineer() {
        var old = WorkOrderFields.EMPTY.withExpectedCompletionDate(REQUIRED);
        var order = new OaIssueMerge.WorkOrder(WorkOrderFields.EMPTY, old);
        assertThat(order.merge(dateItem("", EXPECTED.toString()))).isFalse();
        assertThat(order.current().expectedCompletionDate()).isNull();
        assertThat(order.applied().expectedCompletionDate()).isNull();
        assertThat(order.merge(dateItem("工程师", EXPECTED.toString()))).isFalse();
        assertThat(order.current().expectedCompletionDate()).isEqualTo(EXPECTED);
        assertThat(order.applied().expectedCompletionDate()).isEqualTo(EXPECTED);
    }

    @Test
    void flagsNonemptyManualDateAndKeepsBaselineForInvalidEngineerPlaceholders() {
        var old = WorkOrderFields.EMPTY.withExpectedCompletionDate(REQUIRED);
        var manual = WorkOrderFields.EMPTY.withExpectedCompletionDate(EXPECTED);
        var order = new OaIssueMerge.WorkOrder(manual, old);
        assertThat(order.merge(dateItem("", REQUIRED.toString()))).isTrue();
        assertThat(order.current().expectedCompletionDate()).isEqualTo(EXPECTED);
        assertThat(order.applied().expectedCompletionDate()).isEqualTo(REQUIRED);
        for (String placeholder : List.of("—", "，、", "长".repeat(121))) {
            var untouched = new OaIssueMerge.WorkOrder(old, old);
            assertThat(untouched.merge(dateItem(placeholder, EXPECTED.toString()))).isTrue();
            assertThat(untouched.current().expectedCompletionDate()).isEqualTo(REQUIRED);
            assertThat(untouched.applied().expectedCompletionDate()).isEqualTo(REQUIRED);
        }
    }

    @Test
    void resolvesWhenOaExplicitlyUnarchivedOrArchiveDateMissing() {
        var noArchive = OaIssueLifecycle.evaluate(item(Map.of("SHIJWCRQ", RESOLVED_ON.toString())), null);
        assertThat(noArchive).isEqualTo(new OaIssueLifecycle(RESOLVED, null, RESOLVED_ON, true, false));
        for (String archive : List.of(ARCHIVED_ON.toString(), "2026-02-30")) {
            var source = item(Map.of("SHIJWCRQ", RESOLVED_ON.toString(), "GUIDRQ", archive, "LIUCZT", "未归档"));
            assertThat(OaIssueLifecycle.evaluate(source, null))
                    .isEqualTo(new OaIssueLifecycle(RESOLVED, null, RESOLVED_ON, true, true));
        }
        var archived = item(Map.of("SHIJWCRQ", RESOLVED_ON.toString(), "GUIDRQ", ARCHIVED_ON.toString(), "LIUCZT", "已归档"));
        assertThat(OaIssueLifecycle.evaluate(archived, null))
                .isEqualTo(new OaIssueLifecycle(CLOSED, ARCHIVED_ON, RESOLVED_ON, true, false));
    }

    @Test
    void keepsHistoricalStateAndDatesWhenOaArchiveDateIsInvalidOrConflicted() {
        var before = stored(CLOSED, null, ARCHIVED_ON, RESOLVED_ON);
        var invalid = item(Map.of("SHIJWCRQ", RESOLVED_ON.toString(), "GUIDRQ", "2026-02-30", "LIUCZT", "已归档"));
        var conflicting = item(
                Map.of("SHIJWCRQ", RESOLVED_ON.toString(), "GUIDRQ", "2026-11-26", "LIUCZT", "已归档"),
                Map.of("SHIJWCRQ", RESOLVED_ON.toString(), "GUIDRQ", "2026-11-27", "LIUCZT", "已归档"));
        for (var source : List.of(invalid, conflicting)) {
            var result = OaIssueLifecycle.evaluate(source, before);
            assertThat(result).isEqualTo(new OaIssueLifecycle(CLOSED, ARCHIVED_ON, RESOLVED_ON, false, true));
            assertThat(result.changed(before)).isFalse();
        }
    }

    @Test
    void parsesExpectedDateAndPreservesOmissionButAllowsExplicitClearing() throws Exception {
        var input = json.readValue("{\"expectedCompletionDate\":\"2026-12-05\"}", Create.class);
        assertThat(rules.createWorkOrder(input).expectedCompletionDate()).isEqualTo(EXPECTED);
        var before = stored(IN_PROGRESS, EXPECTED, null, null);
        assertThat(editedExpectedDate(before, "{}")).isEqualTo(EXPECTED);
        assertThat(editedExpectedDate(before, "{\"expectedCompletionDate\":null}")).isNull();
        assertThat(editedExpectedDate(before, "{\"expectedCompletionDate\":\"\"}")).isNull();
        assertThatThrownBy(() -> editedExpectedDate(before, "{\"expectedCompletionDate\":\"2026-02-30\"}"))
                .isInstanceOfSatisfying(ApiException.class, failure ->
                        assertThat(failure.details().get("fieldErrors")).isInstanceOfSatisfying(Map.class,
                                errors -> assertThat(errors.containsKey("expectedCompletionDate")).isTrue()));
    }

    @Test
    void rejectsManualExpectedDateChangesForBothTerminalStatuses() throws Exception {
        var request = json.readValue("{\"version\":\"0\",\"expectedCompletionDate\":null}", Update.class);
        for (var status : List.of(RESOLVED, CLOSED)) {
            var before = stored(status, EXPECTED, null, RESOLVED_ON);
            assertThatThrownBy(() -> rules.requireEditable(before, request))
                    .isInstanceOfSatisfying(ApiException.class,
                            failure -> assertThat(failure.errorCode()).isEqualTo("INVALID_TRANSITION"));
        }
    }

    private LocalDate editedExpectedDate(Stored before, String payload) throws Exception {
        var input = json.readValue(payload, Update.class);
        return rules.edit(before, input, null, null, null, Links.EMPTY).workOrderFields().expectedCompletionDate();
    }

    private static Stored stored(Status status, LocalDate expected, LocalDate actual, LocalDate resolvedOn) {
        return new Stored(1L, "TEST-1", "工单", Type.REQUIREMENT, status, null, null, null, null, null,
                null, null, null, null, null, 1L, REQUIRED,
                null, null, null, resolvedOn, null, null, null, "<p>工单</p>", null, null, null,
                null, null, null, null, REQUIRED, expected, actual, false, 0L);
    }

    private OaIssueBatch.Item dateItem(String engineer, String expected) {
        return item(Map.of("WENTCLGCS", engineer, "YUJJCRQ", REQUIRED.toString(), "YUJWCRQ", expected));
    }

    @SafeVarargs
    private final OaIssueBatch.Item item(Map<String, String>... data) {
        var rows = json.createArrayNode();
        for (var row : data) rows.add(json.valueToTree(row));
        return new OaIssueBatch.Item("TEST-1", List.of(), rows);
    }
}
