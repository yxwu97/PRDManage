package com.prdmanage.module.issue;

import static com.prdmanage.module.issue.IssueTypes.*;
import static com.prdmanage.module.issue.IssueTypes.Status.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.prdmanage.common.ApiException;
import com.prdmanage.common.BusinessClock;
import com.prdmanage.common.CurrentUser;
import com.prdmanage.module.issue.IssueHistoricalDateMapper.DateRow;
import com.prdmanage.module.issue.IssueMapper.Stored;
import com.prdmanage.module.issue.OaIssueSourceMapper.Mapping;
import com.prdmanage.module.system.OperationAudit;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.ArgumentCaptor;
import org.springframework.http.HttpStatus;

class IssueHistoricalDateServiceTest {
    private static final CurrentUser ADMIN = new CurrentUser(7, "U007", "会话姓名", true);
    private static final LocalDate PROPOSED = LocalDate.parse("2025-08-01");
    private static final LocalDate REQUIRED = PROPOSED.plusDays(2);
    private static final LocalDate EXPECTED = PROPOSED.plusDays(3);
    private static final LocalDate ACTUAL = PROPOSED.plusDays(4);
    private static final LocalDate ARCHIVED = PROPOSED.plusDays(5);
    private static final LocalDate CUTOFF = LocalDate.parse("2025-11-30");
    private static final Instant NOW = Instant.parse("2026-11-29T16:10:00Z");
    private final IssueHistoricalDateMapper mapper = mock(IssueHistoricalDateMapper.class);
    private final IssueMapper issues = mock(IssueMapper.class);
    private final OperationAudit audit = mock(OperationAudit.class);
    private final BusinessClock clock = new BusinessClock() {
        @Override
        public Instant now() {
            return NOW;
        }
    };
    private final IssueHistoricalDateService service = new IssueHistoricalDateService(mapper, issues, audit, clock);
    private final ObjectMapper json = new ObjectMapper();

    @ParameterizedTest
    @MethodSource("fallbackDates")
    void resolvesBothFieldsIndependentlyFromTheOriginalDates(LocalDate actual, LocalDate expected, LocalDate required,
            LocalDate archived, LocalDate fill, String source) {
        var dates = IssueHistoricalDateService.resolveDates(row(1, CLOSED, actual, expected, required, archived, null));
        assertThat(dates.targetActualCompletionDate()).isEqualTo(actual == null ? fill : actual);
        assertThat(dates.targetExpectedCompletionDate()).isEqualTo(expected == null ? fill : expected);
        assertThat(dates.actualDateSource()).isEqualTo(actual == null ? source : null);
        assertThat(dates.expectedDateSource()).isEqualTo(expected == null ? source : null);
    }

    private static Stream<Arguments> fallbackDates() {
        return Stream.of(
                Arguments.of(null, EXPECTED, REQUIRED, ARCHIVED, EXPECTED, "预计完成日期"),
                Arguments.of(ACTUAL, null, REQUIRED, ARCHIVED, ACTUAL, "实际完成日期"),
                Arguments.of(null, null, REQUIRED, ARCHIVED, REQUIRED, "要求完成日期"),
                Arguments.of(null, null, null, ARCHIVED, ARCHIVED, "归档日期"),
                Arguments.of(null, null, null, null, PROPOSED, "申请日期"),
                Arguments.of(ACTUAL, EXPECTED, REQUIRED, ARCHIVED, null, null));
    }

    @Test
    void previewsCandidatesForTheDefaultOrExplicitCutoff() {
        var row = row(1, CLOSED, null, EXPECTED, REQUIRED, ARCHIVED, null);
        when(mapper.candidates(CUTOFF, 10L, 10)).thenReturn(List.of(row));
        when(mapper.countCandidates(CUTOFF)).thenReturn(12);
        var result = service.candidates(ADMIN, null, 2, 10);
        assertThat(result.defaultCutoffDate()).isEqualTo(CUTOFF);
        assertThat(result.cutoffDate()).isEqualTo(CUTOFF);
        assertThat(result.page().items()).containsExactly(IssueHistoricalDateService.resolveDates(row));
        assertThat(result.page().total()).isEqualTo(12);
        assertThat(service.candidates(ADMIN, PROPOSED.toString(), 1, 10).cutoffDate()).isEqualTo(PROPOSED);
        verify(mapper).candidates(PROPOSED, 0L, 10);
        assertThatThrownBy(() -> service.candidates(ADMIN, "0999-01-01", 1, 10))
                .isInstanceOfSatisfying(ApiException.class, error -> assertCode(error, 422, "VALIDATION_FAILED"));
    }

    @Test
    void aPreviouslyManualRowWithAnOaSourceCannotBeBackfilled() {
        var manual = row(1, CLOSED, null, EXPECTED, REQUIRED, ARCHIVED, null);
        var imported = new DateRow(2L, "OA", "工单", CLOSED, PROPOSED, ARCHIVED, REQUIRED, null, null, 3, null, true);
        when(mapper.lockSelected(anyCollection())).thenReturn(List.of(manual, imported));
        assertThatThrownBy(() -> service.execute(ADMIN, selected(item(1), item(2))))
                .isInstanceOfSatisfying(ApiException.class, error -> assertCode(error, 409, "OA_SOURCE_READ_ONLY"));
        verify(mapper, never()).update(any(), any(), any());
        verifyNoInteractions(audit);
    }

    @Test
    void selectedUpdatesAppendSingleFieldNoteAndSkipIneligibleRows() {
        var eligible = row(1, CLOSED, null, EXPECTED, REQUIRED, ARCHIVED, "原说明\nOA同步关闭日期说明：原归档");
        var filled = row(2, CLOSED, ACTUAL, EXPECTED, REQUIRED, ARCHIVED, null);
        var open = row(3, IN_PROGRESS, null, null, REQUIRED, null, null);
        when(mapper.lockSelected(anyCollection())).thenAnswer(call -> {
            assertThat(call.<Collection<Long>>getArgument(0)).containsExactly(1L, 2L, 3L);
            return List.of(eligible, filled, open);
        });
        when(issues.historicalActorName(ADMIN.id())).thenReturn("管理员\n姓名");

        assertThat(service.execute(ADMIN, selected(item(3), item(2), item(1))))
                .isEqualTo(new HistoricalStatusResult(1, 2));
        var timestamp = LocalDateTime.parse("2026-11-29T16:10:00");
        verify(mapper).update(IssueHistoricalDateService.resolveDates(eligible), eligible.description()
                + "\n历史日期更新：实际完成日期更新为2025-08-04（取自预计完成日期），更新日期20261130，更新人：管理员 姓名",
                timestamp);
        var summary = ArgumentCaptor.forClass(JsonNode.class);
        verify(audit).record(eq(ADMIN.id()), eq("ISSUE"), eq(1L), eq("HISTORICAL_DATE"), summary.capture());
        assertThat(summary.getValue().path("actualCompletionDateBefore").isNull()).isTrue();
        assertThat(summary.getValue().path("actualCompletionDateAfter").asText()).isEqualTo(EXPECTED.toString());
        assertThat(summary.getValue().path("actualDateSource").asText()).isEqualTo("预计完成日期");
        assertThat(summary.getValue().path("expectedDateSource").isNull()).isTrue();
    }

    @Test
    void fillsBothDatesFromArchiveAndCountsUnicodeCodePointsForAllMatching() {
        String line = "历史日期更新：实际完成日期更新为2025-08-06（取自归档日期），预计完成日期更新为2025-08-06（取自归档日期），"
                + "更新日期20261130，更新人：管理员姓名";
        String description = "😀".repeat(10_000 - line.length() - 1);
        var row = row(1, CLOSED, null, null, null, ARCHIVED, description);
        when(mapper.lockMatching(CUTOFF)).thenReturn(List.of(row));
        when(issues.historicalActorName(ADMIN.id())).thenReturn("管理员姓名");
        assertThat(service.execute(ADMIN, allMatching())).isEqualTo(new HistoricalStatusResult(1, 0));
        verify(mapper).update(eq(IssueHistoricalDateService.resolveDates(row)), eq(description + "\n" + line), any());
    }

    @Test
    void rejectsTheWholeBatchWhenAnAppendedDescriptionWouldExceedTheLimit() {
        var good = row(1, CLOSED, ACTUAL, null, null, null, "");
        var tooLong = row(2, CLOSED, null, null, null, null, "😀".repeat(10_000));
        when(mapper.lockMatching(CUTOFF)).thenReturn(List.of(good, tooLong));
        when(issues.historicalActorName(ADMIN.id())).thenReturn("管理员姓名");
        assertThatThrownBy(() -> service.execute(ADMIN, allMatching()))
                .isInstanceOfSatisfying(ApiException.class, error -> assertValidation(error, "description", "WORK-2"));
        verifyNoWrites();
    }

    @Test
    void rejectsSelectedRowsOutsideCutoffOrWithAnOldVersion() {
        var late = new DateRow(2, "WORK-2", "工单", CLOSED, CUTOFF.plusDays(1), null, null, null, null, 3, null, false);
        when(mapper.lockSelected(anyCollection())).thenReturn(List.of(late));
        assertThatThrownBy(() -> service.execute(ADMIN, selected(item(2))))
                .isInstanceOfSatisfying(ApiException.class, error -> assertValidation(error, "cutoffDate", "WORK-2"));
        assertThatThrownBy(() -> service.execute(ADMIN, selected(new BatchStatusItem(2L, 2L))))
                .isInstanceOfSatisfying(ApiException.class, error -> assertCode(error, 409, "VERSION_CONFLICT"));
        verifyNoWrites();
    }

    @Test
    void rejectsNonAdministratorsBeforeQueryingOrUpdating() {
        var viewer = new CurrentUser(8, "U008", "普通人员", false);
        assertThatThrownBy(() -> service.candidates(viewer, null, 1, 10))
                .isInstanceOfSatisfying(ApiException.class, error -> assertCode(error, 403, "OPERATION_FORBIDDEN"));
        assertThatThrownBy(() -> service.execute(viewer, allMatching()))
                .isInstanceOfSatisfying(ApiException.class, error -> assertCode(error, 403, "OPERATION_FORBIDDEN"));
        verifyNoInteractions(mapper, issues, audit);
    }

    @Test
    void roundTripsProtectedMappingsAndCopiesWithoutAddingAnUnsetFlag() throws Exception {
        var protectedMapping = json.readValue("{\"historicalDatesFilled\":true}", Mapping.class);
        assertThat(protectedMapping.withOwners(List.of(7L), true).historicalDatesFilled()).isTrue();
        assertThat(protectedMapping.withExpectedCompletionDate(EXPECTED).historicalDatesFilled()).isTrue();
        var mapped = protectedMapping.withCloseNote("原归档");
        assertThat(json.readValue(json.writeValueAsString(mapped), Mapping.class).historicalDatesFilled()).isTrue();
        assertThat(json.valueToTree(mapped).has("historicalClosed")).isFalse();
        var existing = json.readValue("{\"historicalClosed\":true}", Mapping.class);
        assertThat(existing.historicalDatesFilled()).isFalse();
        assertThat(json.valueToTree(existing).path("historicalClosed").booleanValue()).isTrue();
        assertThat(json.valueToTree(existing).has("historicalDatesFilled")).isFalse();
        var legacy = json.readValue("{\"historicalClosed\":false}", Mapping.class);
        assertThat(legacy.historicalClosed()).isFalse();
        assertThat(json.valueToTree(legacy).has("historicalClosed")).isFalse();
    }

    @Test
    void oaArchivePreservesFilledActualDateWhenOaDatesAreMissingAndUsesRealDatesWhenPresent() {
        String oaNote = "OA同步关闭日期说明：取自OA归档日期（2025-08-06）";
        String description = "原说明\n" + oaNote + "\n历史日期更新：本次补齐";
        var before = closedIssue(description);
        var missing = oaItem(Map.of("GUIDRQ", ARCHIVED.toString(), "SHIJWCRQ", "2025-02-30"));
        var retained = OaIssueLifecycle.evaluate(missing, before, false, true, PROPOSED);
        assertThat(retained.actualCompletionDate()).isEqualTo(ARCHIVED);
        assertThat(retained.mergeNote(description, oaNote).description()).isEqualTo(description);
        assertThat(OaIssueLifecycle.evaluate(missing, before, false, false, PROPOSED).actualCompletionDate()).isNull();

        var supplied = oaItem(Map.of("GUIDRQ", ARCHIVED.toString(), "SHIJWCRQ", ACTUAL.toString()));
        assertThat(OaIssueLifecycle.evaluate(supplied, before, false, true, PROPOSED).actualCompletionDate())
                .isEqualTo(ACTUAL);
    }

    private OaIssueBatch.Item oaItem(Map<String, String> fields) {
        return new OaIssueBatch.Item("WORK-1", List.of(), json.createArrayNode().add(json.<JsonNode>valueToTree(fields)));
    }

    private static Stored closedIssue(String description) {
        return new Stored(1L, "WORK-1", "工单", Type.REQUIREMENT, CLOSED, null, null, null, null, null,
                null, null, null, null, null, 1L, PROPOSED, null, null, null, null, null, null, ARCHIVED,
                "<p>工单</p>", null, null, description, null, null, null, null, null, ARCHIVED, ARCHIVED, true, 3L);
    }

    private static DateRow row(long id, Status status, LocalDate actual, LocalDate expected, LocalDate required,
                               LocalDate closedOn, String description) {
        return new DateRow(id, "WORK-" + id, "工单", status, PROPOSED, closedOn, required, expected, actual, 3, description, false);
    }

    private static BatchStatusItem item(long id) {
        return new BatchStatusItem(id, 3L);
    }

    private static HistoricalStatusRequest selected(BatchStatusItem... items) {
        return new HistoricalStatusRequest(CUTOFF.toString(), HistoricalScope.SELECTED, List.of(items));
    }

    private static HistoricalStatusRequest allMatching() {
        return new HistoricalStatusRequest(CUTOFF.toString(), HistoricalScope.ALL_MATCHING, null);
    }

    private void verifyNoWrites() {
        verify(mapper, never()).update(any(), any(), any());
        verifyNoInteractions(audit);
    }

    private static void assertValidation(ApiException error, String field, String conflict) {
        assertCode(error, 422, "VALIDATION_FAILED");
        assertThat(error.details().get("conflicts")).isEqualTo(List.of(conflict));
        assertThat(error.details().get("fieldErrors")).isEqualTo(Map.of(field, error.getMessage()));
    }

    private static void assertCode(ApiException error, int status, String code) {
        assertThat(error.status()).isEqualTo(HttpStatus.valueOf(status));
        assertThat(error.errorCode()).isEqualTo(code);
    }
}
