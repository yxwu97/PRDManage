package com.prdmanage.module.issue;

import static com.prdmanage.module.issue.IssueTypes.*;
import static com.prdmanage.module.issue.IssueTypes.Status.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.prdmanage.common.ApiException;
import com.prdmanage.common.BusinessClock;
import com.prdmanage.common.CurrentUser;
import com.prdmanage.module.access.ObjectAccessService;
import com.prdmanage.module.access.ObjectScopePolicy.SqlScope;
import com.prdmanage.module.access.TargetType;
import com.prdmanage.module.issue.IssueMapper.HistoricalRow;
import com.prdmanage.module.system.OperationAudit;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

class IssueHistoricalStatusAndDrillFilterTest {
    private static final Instant NOW = Instant.parse("2026-11-29T16:10:00Z");
    private static final LocalDate TODAY = LocalDate.parse("2026-11-30");
    private static final LocalDate CUTOFF = LocalDate.parse("2025-11-30");
    private static final CurrentUser ADMIN = new CurrentUser(7, "U007", "会话姓名", true);
    private final TestMapper issues = new TestMapper();
    private final List<TransitionWrite> transitions = new ArrayList<>();
    private final List<JsonNode> auditSummaries = new ArrayList<>();
    private final BusinessClock clock = new BusinessClock() {
        @Override
        public Instant now() {
            return NOW;
        }
    };
    private final IssueHistoricalStatusService service = new IssueHistoricalStatusService(issues,
            new IssueRelations(null, clock) {
                @Override
                void log(long id, Status source, Status target, TransitionAction action, long actor, LocalDateTime now) {
                    transitions.add(new TransitionWrite(id, source, target, action, actor));
                }
            }, new OperationAudit(null, clock) {
                @Override
                public void record(Long actor, String type, long id, String action, JsonNode summary) {
                    assertThat(actor).isEqualTo(ADMIN.id());
                    assertThat(type).isEqualTo("ISSUE");
                    assertThat(id).isEqualTo(1L);
                    assertThat(action).isEqualTo("HISTORICAL_STATUS");
                    auditSummaries.add(summary);
                }
            }, clock);
    private final ObjectMapper json = new ObjectMapper();

    @Test
    void previewsTheDefaultCutoffAndRespectsCustomPagination() {
        assertThat(service.candidates(ADMIN, null, 2, 10).cutoffDate()).isEqualTo(CUTOFF);
        var custom = CUTOFF.minusMonths(1);
        var page = service.candidates(ADMIN, custom.toString(), 2, 20);
        assertThat(page.defaultCutoffDate()).isEqualTo(CUTOFF);
        assertThat(page.cutoffDate()).isEqualTo(custom);
        assertThat(issues.previews).containsExactly(
                new Preview(CUTOFF, 10L, 10), new Preview(custom, 20L, 20));
    }

    @Test
    void closesOnlySelectedEligibleRowsAndKeepsCompatibleTransitionAction() {
        var open = row(1, IN_PROGRESS, CUTOFF, "原说明");
        var closed = row(2, CLOSED, CUTOFF, "既有说明");
        issues.rows = List.of(open, closed);

        var result = service.execute(ADMIN, selection(new BatchStatusItem(2L, 3L), new BatchStatusItem(1L, 3L)));

        assertThat(result).isEqualTo(new HistoricalStatusResult(1, 1));
        assertThat(issues.lockedIds).containsExactly(1L, 2L);
        assertThat(issues.closures).containsExactly(new Closure(open,
                "原说明\n强制历史状态更新，源状态：处理中，更新日期20261130，更新人：管理员姓名", ADMIN.id(), TODAY));
        assertThat(transitions).containsExactly(
                new TransitionWrite(open.id(), IN_PROGRESS, CLOSED, TransitionAction.BATCH_STATUS, ADMIN.id()));
        assertThat(auditSummaries).hasSize(1);
        var summary = auditSummaries.getFirst();
        assertThat(summary.path("actualCompletionDateAfter").asText()).isEqualTo(CUTOFF.toString());
        assertThat(summary.path("cutoffDate").asText()).isEqualTo(CUTOFF.toString());
    }

    @Test
    void writesHistoryForAllMatchingAndStartsEmptyDescriptionsWithTheNote() {
        var pending = row(1, UNASSIGNED, CUTOFF, "");
        issues.rows = List.of(pending);
        assertThat(service.execute(ADMIN, new HistoricalStatusRequest(CUTOFF.toString(), HistoricalScope.ALL_MATCHING, null)))
                .isEqualTo(new HistoricalStatusResult(1, 0));
        assertThat(issues.lockedCutoff).isEqualTo(CUTOFF);
        assertThat(issues.closures).containsExactly(new Closure(pending,
                "强制历史状态更新，源状态：未分派，更新日期20261130，更新人：管理员姓名", ADMIN.id(), TODAY));
    }

    @Test
    void oldSelectionsCannotCloseAnIssueImportedAfterPreview() {
        var imported = new HistoricalRow(2L, "OA", IN_PROGRESS, CUTOFF, null, CUTOFF, null, 3, true);
        issues.rows = List.of(row(1L, IN_PROGRESS, CUTOFF, null), imported);
        assertThatThrownBy(() -> service.execute(ADMIN, selection(new BatchStatusItem(1L, 3L), new BatchStatusItem(2L, 3L))))
                .isInstanceOfSatisfying(ApiException.class, failure ->
                        assertThat(failure.errorCode()).isEqualTo("OA_SOURCE_READ_ONLY"));
        verifyNoChanges();
    }

    @Test
    void rejectsAnOutsideCutoffRecordBeforeAnyWritesEvenWhenItsVersionMatches() {
        var eligible = row(1, UNASSIGNED, CUTOFF, null);
        var outside = row(2, RESOLVED, CUTOFF.plusDays(1), "原说明");
        issues.rows = List.of(eligible, outside);
        assertThatThrownBy(() -> service.execute(ADMIN, selection(new BatchStatusItem(1L, 3L), new BatchStatusItem(2L, 3L))))
                .isInstanceOfSatisfying(ApiException.class, error -> assertConflict(error, "WORK-2", "cutoffDate"));
        verifyNoChanges();
    }

    @Test
    void rejectsVersionMismatchesEvenWhenTheSelectedIssueIsAlreadyClosed() {
        var closed = row(1, CLOSED, CUTOFF, null);
        issues.rows = List.of(closed);
        assertThatThrownBy(() -> service.execute(ADMIN, selection(new BatchStatusItem(1L, 2L))))
                .isInstanceOfSatisfying(ApiException.class, error -> {
                    assertThat(error.status()).isEqualTo(HttpStatus.CONFLICT);
                    assertThat(error.errorCode()).isEqualTo("VERSION_CONFLICT");
                });
        verifyNoChanges();
    }

    @Test
    void rejectsAnOverlongDescriptionWithoutUpdatingAnyOfTheRows() {
        var eligible = row(1, UNASSIGNED, CUTOFF, null);
        var tooLong = row(2, RESOLVED, CUTOFF, "原".repeat(10_000));
        issues.rows = List.of(eligible, tooLong);
        assertThatThrownBy(() -> service.execute(ADMIN, selection(new BatchStatusItem(1L, 3L), new BatchStatusItem(2L, 3L))))
                .isInstanceOfSatisfying(ApiException.class, error -> assertConflict(error, "WORK-2", "description"));
        verifyNoChanges();
    }

    @Test
    void rejectsNonAdministratorsInTheServiceBeforeAnyDatabaseWork() {
        var viewer = new CurrentUser(8, "U008", "普通人员", false);
        assertThatThrownBy(() -> service.candidates(viewer, null, 1, 10))
                .isInstanceOfSatisfying(ApiException.class, IssueHistoricalStatusAndDrillFilterTest::assertForbidden);
        assertThatThrownBy(() -> service.execute(viewer, selection(new BatchStatusItem(1L, 3L))))
                .isInstanceOfSatisfying(ApiException.class, IssueHistoricalStatusAndDrillFilterTest::assertForbidden);
        assertThat(issues.previews).isEmpty();
        assertThat(issues.lockedIds).isEmpty();
        verifyNoChanges();
    }

    @Test
    void appliesTheSameSuperOverdueAndCompletionPredicatesToExports() throws Exception {
        var access = new ObjectAccessService(null, null, null) {
            @Override
            public SqlScope scope(CurrentUser actor, TargetType type, String tableAlias) {
                assertThat(type).isEqualTo(TargetType.ISSUE);
                assertThat(tableAlias).isEqualTo("i");
                return new SqlScope("1=1", Map.of());
            }
        };
        var filters = IssueFilter.fromExport(json.readTree("""
                {"ownerId":"713","superOverdue":true,"completedFrom":"2026-01-01","completedTo":"2026-11-30"}
                """));
        var query = filters.query(ADMIN, access, TODAY, 12);
        assertThat(query.where()).contains("p.role='OWNER'", "i.status<>'CLOSED' AND i.expected_completion_date<:businessDate",
                "DATEDIFF(:businessDate, i.expected_completion_date) > :superOverdueDays",
                "i.status IN ('RESOLVED','CLOSED')",
                "COALESCE(i.actual_completion_date, i.resolved_on, i.closed_on) >= :completedFrom",
                "COALESCE(i.actual_completion_date, i.resolved_on, i.closed_on) <= :completedTo");
        assertThat(query.params()).containsEntry("owner", 713L).containsEntry("businessDate", TODAY)
                .containsEntry("superOverdueDays", 12).containsEntry("completedFrom", TODAY.withDayOfYear(1))
                .containsEntry("completedTo", TODAY);
        assertThatThrownBy(() -> IssueFilter.fromExport(json.readTree("""
                {"completedFrom":"2026-11-30","completedTo":"2026-11-01"}
                """))).isInstanceOf(ApiException.class).hasMessage("完成截止日期不能早于起始日期");
    }

    private static HistoricalRow row(long id, Status status, LocalDate proposedOn, String description) {
        return new HistoricalRow(id, "WORK-" + id, status, proposedOn, null, proposedOn, description, 3, false);
    }

    private static HistoricalStatusRequest selection(BatchStatusItem... items) {
        return new HistoricalStatusRequest(CUTOFF.toString(), HistoricalScope.SELECTED, List.of(items));
    }

    private static void assertForbidden(ApiException error) {
        assertThat(error.status()).isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(error.errorCode()).isEqualTo("OPERATION_FORBIDDEN");
    }

    private static void assertConflict(ApiException error, String issueNo, String field) {
        assertThat(error.status()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
        assertThat(error.errorCode()).isEqualTo("VALIDATION_FAILED");
        assertThat(error.details().get("conflicts")).isEqualTo(List.of(issueNo));
        assertThat(error.details().get("fieldErrors")).isEqualTo(Map.of(field, error.getMessage()));
    }

    private void verifyNoChanges() {
        assertThat(issues.closures).isEmpty();
        assertThat(transitions).isEmpty();
        assertThat(auditSummaries).isEmpty();
    }

    private static class TestMapper extends IssueMapper {
        private List<HistoricalRow> rows = List.of();
        private List<Long> lockedIds = List.of();
        private LocalDate lockedCutoff;
        private final List<Preview> previews = new ArrayList<>();
        private final List<Closure> closures = new ArrayList<>();

        TestMapper() {
            super(null, null);
        }

        @Override
        List<HistoricalCandidate> historicalCandidates(LocalDate cutoff, long offset, int size) {
            previews.add(new Preview(cutoff, offset, size));
            return List.of();
        }

        @Override
        int countHistoricalCandidates(LocalDate cutoff) {
            return 0;
        }

        @Override
        List<HistoricalRow> lockHistorical(Collection<Long> ids) {
            lockedIds = List.copyOf(ids);
            return rows;
        }

        @Override
        List<HistoricalRow> lockHistorical(LocalDate cutoff) {
            lockedCutoff = cutoff;
            return rows;
        }

        @Override
        String historicalActorName(long id) {
            assertThat(id).isEqualTo(ADMIN.id());
            return "管理员姓名";
        }

        @Override
        void updateHistoricalClose(HistoricalRow row, String description, long actor, LocalDate closedOn,
                                   LocalDateTime now) {
            closures.add(new Closure(row, description, actor, closedOn));
        }
    }

    private record Preview(LocalDate cutoff, long offset, int size) {}
    private record Closure(HistoricalRow row, String description, long actor, LocalDate closedOn) {}
    private record TransitionWrite(long id, Status source, Status target, TransitionAction action, long actor) {}
}
