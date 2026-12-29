package com.prdmanage.module.presales;

import static com.prdmanage.module.presales.PresalesTypes.*;
import static com.prdmanage.module.presales.PresalesTypes.Status.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.prdmanage.common.ApiException;
import com.prdmanage.common.BusinessClock;
import com.prdmanage.common.CurrentUser;
import com.prdmanage.module.presales.PresalesMapper.HistoricalRow;
import com.prdmanage.module.presales.PresalesMapper.Stored;
import com.prdmanage.module.system.OperationAudit;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class PresalesExpectedDateAndHistoricalStatusTest {
    private static final Instant NOW = Instant.parse("2026-11-29T17:00:00Z");
    private static final LocalDateTime UTC = LocalDateTime.ofInstant(NOW, ZoneOffset.UTC);
    private static final LocalDate TODAY = LocalDate.of(2026, 11, 30);
    private static final LocalDate CUTOFF = TODAY.minusYears(1);
    private static final LocalDate PROPOSED = CUTOFF.minusDays(10);
    private static final LocalDate REQUIRED = PROPOSED.plusDays(1);
    private static final LocalDate EXPECTED = PROPOSED.plusDays(2);
    private static final LocalDate ACTUAL = PROPOSED.plusDays(3);
    private static final CurrentUser ADMIN = new CurrentUser(12L, "admin", "旧显示名", true);
    private static final String ACTOR_NAME = "验收管理员";
    private final PresalesMapper supports = mock(PresalesMapper.class);
    private final PresalesRelations relations = mock(PresalesRelations.class);
    private final OperationAudit audit = mock(OperationAudit.class);
    private final BusinessClock clock = new BusinessClock() {
        @Override
        public Instant now() {
            return NOW;
        }
    };
    private final PresalesHistoricalStatusService service = new PresalesHistoricalStatusService(supports, relations, audit, clock);

    @BeforeEach
    void actorNameFromUserTable() {
        when(supports.historicalActorName(ADMIN.id())).thenReturn(ACTOR_NAME);
    }

    @Test
    void manualExpectedDateRemainsSupportedOnlyForLegacyTaskAndConstructionRecords() throws Exception {
        var json = new ObjectMapper();
        var rules = new PresalesRules(null);
        for (var workflow : List.of(Workflow.SER01, Workflow.SER02)) {
            assertThatThrownBy(() -> PresalesRules.requireEditableExpectedDate(workflow))
                    .isInstanceOfSatisfying(ApiException.class, error -> assertThat(error.status().value()).isEqualTo(422));
        }
        for (var workflow : List.of(Workflow.COM04, Workflow.BSAL05)) PresalesRules.requireEditableExpectedDate(workflow);
        var before = mock(Stored.class);
        when(before.title()).thenReturn("售前测试");
        when(before.proposedOn()).thenReturn(PROPOSED);
        when(before.proposedBy()).thenReturn(ADMIN.id());
        when(before.expectedCompletionDate()).thenReturn(EXPECTED);
        when(before.links()).thenReturn(com.prdmanage.module.issue.IssueObjectLinks.Links.EMPTY);
        var edited = json.readValue("{\"version\":\"9\",\"expectedCompletionDate\":\"2025-11-23\"}", Update.class);
        assertThat(rules.edit(ADMIN, before, edited).expectedCompletionDate()).isEqualTo(ACTUAL);
        var omitted = json.readValue("{\"version\":\"9\"}", Update.class);
        assertThat(rules.edit(ADMIN, before, omitted).expectedCompletionDate()).isEqualTo(EXPECTED);
        for (String value : List.of("null", "\"\"")) {
            var cleared = json.readValue("{\"version\":\"9\",\"expectedCompletionDate\":" + value + "}", Update.class);
            assertThat(rules.edit(ADMIN, before, cleared).expectedCompletionDate()).isNull();
        }
    }

    @Test
    void rechecksSourceAfterLockingOldSelectedAndAllPreviews() {
        var changed = row(3L, IN_PROGRESS, PROPOSED, null, null, null, null);
        when(supports.lockHistoricalCandidate(3L)).thenReturn(Optional.of(changed));
        when(supports.lockHistoricalCandidates(CUTOFF)).thenReturn(List.of(changed));
        doThrow(com.prdmanage.module.access.OaSourcePolicy.readOnly()).when(supports).requireManualRows(List.of(changed));
        for (var request : List.of(selection(changed),
                new HistoricalStatusRequest(CUTOFF.toString(), HistoricalScope.ALL_MATCHING, null))) {
            assertThatThrownBy(() -> service.execute(ADMIN, request)).isInstanceOfSatisfying(ApiException.class,
                    error -> assertThat(error.errorCode()).isEqualTo("OA_SOURCE_READ_ONLY"));
        }
        assertNoWrites();
    }

    @Test
    void closesAllFourRowsUsingArchivePriorityAndCompatibleAudit() {
        var archived = row(1L, RESOLVED, PROPOSED, ACTUAL, EXPECTED, REQUIRED, "旧说明");
        var expected = row(2L, IN_PROGRESS, PROPOSED, null, EXPECTED, REQUIRED, null);
        var required = row(3L, UNASSIGNED, PROPOSED, null, null, REQUIRED, null);
        var proposed = row(4L, UNASSIGNED, PROPOSED, null, null, null, "");
        when(supports.lockHistoricalCandidates(CUTOFF)).thenReturn(List.of(archived, expected, required, proposed));
        assertThat(service.execute(ADMIN, new HistoricalStatusRequest(CUTOFF.toString(), HistoricalScope.ALL_MATCHING, null)))
                .isEqualTo(new HistoricalStatusResult(4, 0));
        assertClosed(archived, ACTUAL, "旧说明\n", "已解决");
        assertClosed(expected, EXPECTED, "", "处理中");
        assertClosed(required, REQUIRED, "", "未分派");
        assertClosed(proposed, PROPOSED, "", "未分派");
        var summary = ArgumentCaptor.forClass(JsonNode.class);
        verify(audit).record(eq(ADMIN.id()), eq("PRESALES_SUPPORT"), eq(2L), eq("HISTORICAL_STATUS"), summary.capture());
        assertThat(summary.getValue().path("cutoffDate").asText()).isEqualTo(CUTOFF.toString());
        assertThat(summary.getValue().path("statusBefore").asText()).isEqualTo("IN_PROGRESS");
        assertThat(summary.getValue().path("statusAfter").asText()).isEqualTo("CLOSED");
        assertThat(summary.getValue().path("actualCompletionDateBefore").isNull()).isTrue();
        assertThat(summary.getValue().path("actualCompletionDateAfter").asText()).isEqualTo(EXPECTED.toString());
    }

    @Test
    void locksSelectedInIdOrderAndRejectsOutOfRangeWithoutAnyWrite() {
        var eligible = row(1L, IN_PROGRESS, PROPOSED, null, null, null, "保留");
        var outside = row(2L, UNASSIGNED, CUTOFF.plusDays(1), null, null, null, null);
        when(supports.lockHistoricalCandidate(1L)).thenReturn(Optional.of(eligible));
        when(supports.lockHistoricalCandidate(2L)).thenReturn(Optional.of(outside));
        assertThatThrownBy(() -> service.execute(ADMIN, selection(outside, eligible)))
                .isInstanceOfSatisfying(ApiException.class, exception -> {
                    assertThat(exception.status().value()).isEqualTo(422);
                    assertThat(exception.errorCode()).isEqualTo("VALIDATION_FAILED");
                    assertThat(exception.details().get("conflicts")).isEqualTo(List.of(outside.supportNo()));
                });
        var order = inOrder(supports);
        order.verify(supports).lockHistoricalCandidate(1L);
        order.verify(supports).lockHistoricalCandidate(2L);
        assertNoWrites();
    }

    @Test
    void rejectsStaleVersionThenSkipsAlreadyClosedWithMatchingVersion() {
        var closed = row(1L, CLOSED, PROPOSED, ACTUAL, EXPECTED, REQUIRED, "原说明");
        when(supports.lockHistoricalCandidate(closed.id())).thenReturn(Optional.of(closed));
        var stale = new HistoricalStatusRequest(CUTOFF.toString(), HistoricalScope.SELECTED,
                List.of(new BatchStatusItem(closed.id(), closed.version() - 1)));
        assertThatThrownBy(() -> service.execute(ADMIN, stale)).isInstanceOfSatisfying(ApiException.class, error -> {
            assertThat(error.status().value()).isEqualTo(409);
            assertThat(error.errorCode()).isEqualTo("VERSION_CONFLICT");
        });
        assertThat(service.execute(ADMIN, selection(closed))).isEqualTo(new HistoricalStatusResult(0, 1));
        assertNoWrites();
    }

    @Test
    void rejectsAnyOverlongDescriptionBeforeWritingOtherRows() {
        var valid = row(1L, IN_PROGRESS, PROPOSED, null, null, null, "原说明");
        var overlong = row(2L, RESOLVED, PROPOSED, null, null, null, "字".repeat(10_000));
        when(supports.lockHistoricalCandidates(CUTOFF)).thenReturn(List.of(valid, overlong));
        assertThatThrownBy(() -> service.execute(ADMIN, new HistoricalStatusRequest(CUTOFF.toString(),
                HistoricalScope.ALL_MATCHING, null))).isInstanceOfSatisfying(ApiException.class, error -> {
                    assertThat(error.status().value()).isEqualTo(422);
                    assertThat(error.details().get("conflicts")).isEqualTo(List.of(overlong.supportNo()));
                });
        assertNoWrites();
    }

    @Test
    void validatesAdminAndDefaultsCutoffFromBusinessDate() {
        var reader = new CurrentUser(13, "reader", "普通账号", false);
        assertThatThrownBy(() -> service.candidates(reader, null, 1, 10)).isInstanceOfSatisfying(ApiException.class, error ->
                assertThat(error.status().value()).isEqualTo(403));
        assertThatThrownBy(() -> service.execute(reader, selection())).isInstanceOfSatisfying(ApiException.class, error ->
                assertThat(error.status().value()).isEqualTo(403));
        var page = service.candidates(ADMIN, null, 2, 10);
        assertThat(page.defaultCutoffDate()).isEqualTo(CUTOFF);
        assertThat(page.cutoffDate()).isEqualTo(CUTOFF);
        verify(supports).historicalCandidates(CUTOFF, 10, 10);
    }

    private void assertClosed(HistoricalRow row, LocalDate date, String prefix, String statusLabel) {
        verify(supports).updateHistoricalClose(row, date, prefix + "强制历史状态更新，源状态：" + statusLabel
                + "，更新日期20261130，更新人：" + ACTOR_NAME, ADMIN.id(), TODAY, UTC);
        verify(relations).log(row.id(), row.status(), CLOSED, TransitionAction.BATCH_STATUS, ADMIN.id(),
                "强制历史状态更新", UTC);
    }

    private void assertNoWrites() {
        verify(supports, never()).updateHistoricalClose(any(), any(), any(), anyLong(), any(), any());
        verifyNoInteractions(relations, audit);
    }

    private static HistoricalStatusRequest selection(HistoricalRow... rows) {
        return new HistoricalStatusRequest(CUTOFF.toString(), HistoricalScope.SELECTED,
                java.util.Arrays.stream(rows).map(row -> new BatchStatusItem(row.id(), row.version())).toList());
    }

    private static HistoricalRow row(long id, Status status, LocalDate proposed, LocalDate actual, LocalDate expected,
                                     LocalDate required, String description) {
        return new HistoricalRow(id, "SUP-00000" + id, status, proposed, actual, expected, required, 9L, description);
    }
}
