package com.prdmanage.module.performance.adjustment;

import com.prdmanage.module.performance.review.LegacyPeriodPolicy;
import com.prdmanage.module.performance.review.LegacyReviewReader;

import static com.prdmanage.module.file.UploadPurpose.PERF_ADJUSTMENT_ATTACHMENT;
import static com.prdmanage.module.performance.PerformanceEvaluationRules.ADJUSTMENT_MODULE;
import static com.prdmanage.module.performance.adjustment.PerformanceAdjustmentTypes.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.prdmanage.common.ApiException;
import com.prdmanage.common.BusinessClock;
import com.prdmanage.common.CurrentUser;
import com.prdmanage.module.access.ObjectAccessService;
import com.prdmanage.module.access.ObjectKey;
import com.prdmanage.module.access.TargetType;
import com.prdmanage.module.file.FileBindingService;
import com.prdmanage.module.performance.adjustment.PerformanceAdjustmentMapper.LockedAdjustment;
import com.prdmanage.module.system.OperationAudit;
import com.prdmanage.module.system.permission.PermissionService;
import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLIntegrityConstraintViolationException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;

class PerformanceAdjustmentServiceTest {
    private static final LocalDate TODAY = LocalDate.parse("2026-11-15");
    private static final LocalDateTime NOW = TODAY.atStartOfDay();
    private static final CurrentUser ACTOR = new CurrentUser(11L, "adjuster", "调整人", false);
    private static final long RECIPIENT = 12L;
    private static final long OUTSIDE = 13L;
    private static final long RECORD = 31L;
    private static final long BUSINESS = 52L;

    private final PerformanceAdjustmentMapper mapper = mock(PerformanceAdjustmentMapper.class);
    private final PermissionService permissions = mock(PermissionService.class);
    private final ObjectAccessService access = mock(ObjectAccessService.class);
    private final FileBindingService files = mock(FileBindingService.class);
    private final OperationAudit audit = mock(OperationAudit.class);
    private final BusinessClock clock = mock(BusinessClock.class);
    private final PerformanceAdjustmentService service =
            new PerformanceAdjustmentService(mapper, permissions, access, files, audit, clock, mock(LegacyPeriodPolicy.class), mock(LegacyReviewReader.class));

    @BeforeEach
    void contact() {
        when(clock.businessDate()).thenReturn(TODAY);
    }

    @ParameterizedTest
    @ValueSource(strings = {"202613", "2026-00", "020612", "2026-1"})
    void rejectsInvalidAssessmentMonth(String month) {
        var input = new AdjustmentWrite(month, ModuleType.OTHER, null, RECIPIENT, BigDecimal.ONE, "说明", null, null);
        assertProblem(() -> service.create(ACTOR, input), HttpStatus.UNPROCESSABLE_ENTITY, "VALIDATION_FAILED");
        verifyNoInteractions(mapper, audit);
    }

    @ParameterizedTest
    @CsvSource({"ISSUE,0", "PRESALES_SUPPORT,0", "RD_PROJECT,0", "OTHER,52"})
    void enforcesModuleBusinessBinding(ModuleType module, long businessId) {
        allowRecipient(RECIPIENT, true);
        var input = write(module, businessId == 0 ? null : businessId, RECIPIENT, null);
        assertProblem(() -> service.create(ACTOR, input), HttpStatus.UNPROCESSABLE_ENTITY, "VALIDATION_FAILED");
        verifyNoInteractions(access, audit);
    }

    @ParameterizedTest
    @ValueSource(strings = {"0.0", "0.11", "-1000.0", "999.91"})
    void rejectsOutOfRangeOrImpreciseScores(String score) {
        var input = new AdjustmentWrite("202611", ModuleType.OTHER, null, RECIPIENT,
                new BigDecimal(score), "说明", null, null);
        assertProblem(() -> service.create(ACTOR, input), HttpStatus.UNPROCESSABLE_ENTITY, "VALIDATION_FAILED");
        verifyNoInteractions(mapper, audit);
    }

    @Test
    void acceptsOneOfTheIssueOwnersAndAuditsThePersistedAdjustment() {
        allowRecipient(RECIPIENT, true);
        allowIssue();
        when(mapper.owners(ModuleType.ISSUE, BUSINESS)).thenReturn(List.of(owner(11L), owner(RECIPIENT)));
        when(clock.utcDateTime()).thenReturn(NOW);
        when(mapper.insert(any(), eq(ACTOR.id()), eq(TODAY), eq(NOW))).thenReturn(RECORD);
        var saved = mock(AdjustmentRow.class);
        when(mapper.get(eq(RECORD), any(), any(), eq(TODAY))).thenReturn(Optional.of(saved));

        assertThat(service.create(ACTOR, write(ModuleType.ISSUE, BUSINESS, RECIPIENT, null)).row()).isSameAs(saved);
        var argument = ArgumentCaptor.forClass(AdjustmentWrite.class);
        verify(mapper).insert(argument.capture(), eq(ACTOR.id()), eq(TODAY), eq(NOW));
        assertThat(argument.getValue().assessmentMonth()).isEqualTo("202611");
        assertThat(argument.getValue().adjustmentScore()).isEqualTo(new BigDecimal("2.0"));
        verify(access).requireReadable(ACTOR, new ObjectKey(TargetType.ISSUE, BUSINESS));
        verify(audit).record(ACTOR.id(), ADJUSTMENT_MODULE, RECORD, "CREATE");
    }

    @Test
    void rejectsPeopleOutsideTheIssueOwners() {
        allowRecipient(RECIPIENT, true);
        allowIssue();
        when(mapper.owners(ModuleType.ISSUE, BUSINESS)).thenReturn(List.of(owner(11L), owner(OUTSIDE)));
        assertProblem(() -> service.create(ACTOR, write(ModuleType.ISSUE, BUSINESS, RECIPIENT, null)),
                HttpStatus.UNPROCESSABLE_ENTITY, "VALIDATION_FAILED");
        verify(mapper, never()).insert(any(), anyLong(), any(), any());
        verifyNoInteractions(audit);
    }

    @Test
    void onlyAllowsAnEnabledManualRecipientForAnIssueWithoutOwners() {
        allowRecipient(RECIPIENT, false);
        allowIssue();
        assertProblem(() -> service.create(ACTOR, write(ModuleType.ISSUE, BUSINESS, RECIPIENT, null)),
                HttpStatus.UNPROCESSABLE_ENTITY, "VALIDATION_FAILED");
        verifyNoInteractions(audit);
    }

    @Test
    void disallowsCreatingOrReassigningOutsideDataScope() {
        allowRecipient(RECIPIENT, true);
        when(mapper.lock(RECORD)).thenReturn(Optional.of(new LockedAdjustment(RECIPIENT, 3)));
        var input = write(ModuleType.OTHER, null, OUTSIDE, 3L);
        assertProblem(() -> service.create(ACTOR, input), HttpStatus.FORBIDDEN, "OPERATION_FORBIDDEN");
        assertProblem(() -> service.update(ACTOR, RECORD, input), HttpStatus.FORBIDDEN, "OPERATION_FORBIDDEN");
        verify(mapper, never()).insert(any(), anyLong(), any(), any());
        verify(mapper, never()).updateWithVersion(anyLong(), any(), anyLong(), any(), any());
        verifyNoInteractions(audit);
    }

    @Test
    void mapsOnlyTheFourTupleDuplicateToAnAdjustmentConflict() {
        allowRecipient(RECIPIENT, true);
        when(clock.utcDateTime()).thenReturn(NOW);
        when(mapper.lock(RECORD)).thenReturn(Optional.of(new LockedAdjustment(RECIPIENT, 3)));
        var input = write(ModuleType.OTHER, null, RECIPIENT, 3L);
        var conflict = duplicate("t_performance_adjustment.uq_perf_adj_four_tuple");
        when(mapper.insert(any(), eq(ACTOR.id()), eq(TODAY), eq(NOW)))
                .thenThrow(conflict, duplicate("PRIMARY"));
        when(mapper.updateWithVersion(eq(RECORD), any(), eq(ACTOR.id()), eq(TODAY), eq(NOW)))
                .thenThrow(conflict);
        assertProblem(() -> service.create(ACTOR, input), HttpStatus.CONFLICT, "DUPLICATE_PERFORMANCE_ADJUSTMENT");
        assertProblem(() -> service.update(ACTOR, RECORD, input), HttpStatus.CONFLICT, "DUPLICATE_PERFORMANCE_ADJUSTMENT");
        assertThatThrownBy(() -> service.create(ACTOR, input)).isInstanceOf(DuplicateKeyException.class);
        verifyNoInteractions(audit);
    }

    @Test
    void permitsReadingAProtectedNameAndDeletingTheInScopeAdjustment() {
        allowRecipient(RECIPIENT, true);
        var masked = mock(AdjustmentRow.class);
        when(masked.moduleType()).thenReturn(ModuleType.PRESALES_SUPPORT);
        when(mapper.get(eq(RECORD), any(), any(), eq(TODAY))).thenReturn(Optional.of(masked));
        when(mapper.lock(RECORD)).thenReturn(Optional.of(new LockedAdjustment(RECIPIENT, 3)));
        when(mapper.deleteWithVersion(RECORD, 3)).thenReturn(1);

        var read = service.get(ACTOR, RECORD).row();
        assertThat(read.moduleType()).isEqualTo(ModuleType.PRESALES_SUPPORT);
        assertThat(read.businessReadable()).isFalse();
        assertThat(read.businessName()).isNull();
        service.delete(ACTOR, RECORD, 3);
        verify(audit).record(ACTOR.id(), ADJUSTMENT_MODULE, RECORD, "DELETE");
        var target = new ObjectKey(TargetType.PERFORMANCE_ADJUSTMENT, RECORD);
        var ordered = inOrder(access, files, mapper);
        ordered.verify(access).requireNoCollaborationDependency(target);
        ordered.verify(files).replace(ACTOR, target, Map.of(PERF_ADJUSTMENT_ATTACHMENT, List.of()));
        ordered.verify(mapper).deleteWithVersion(RECORD, 3);
    }

    @Test
    void concealsAdjustmentsOutsideTheOriginalRecipientScope() {
        allowRecipient(RECIPIENT, true);
        when(mapper.lock(RECORD)).thenReturn(Optional.of(new LockedAdjustment(OUTSIDE, 3)));
        var input = write(ModuleType.OTHER, null, RECIPIENT, 3L);
        assertProblem(() -> service.update(ACTOR, RECORD, input), HttpStatus.NOT_FOUND, "RESOURCE_NOT_FOUND");
        assertProblem(() -> service.delete(ACTOR, RECORD, 3L), HttpStatus.NOT_FOUND, "RESOURCE_NOT_FOUND");
        verifyNoInteractions(audit);
    }

    @Test
    void rejectsStaleVersionsForEditAndDelete() {
        allowRecipient(RECIPIENT, true);
        when(mapper.lock(RECORD)).thenReturn(Optional.of(new LockedAdjustment(RECIPIENT, 3)));
        var input = write(ModuleType.OTHER, null, RECIPIENT, 2L);
        assertProblem(() -> service.update(ACTOR, RECORD, input), HttpStatus.CONFLICT, "VERSION_CONFLICT");
        assertProblem(() -> service.delete(ACTOR, RECORD, 2L), HttpStatus.CONFLICT, "VERSION_CONFLICT");
        verifyNoInteractions(audit);
    }

    @ParameterizedTest
    @CsvSource({"6,true,-3.0,-1.0", "0,true,0.0,2.0", "0,false,0.0,2.0"})
    void mapsSharedIssueDeductionAndProtectsHiddenBusinessNames(long overdueDays, boolean visible,
                                                               String deduction, String scoreAfter) throws Exception {
        var result = mock(ResultSet.class);
        when(result.getLong("overdue_days")).thenReturn(overdueDays);
        when(result.getBigDecimal("adjustment_score")).thenReturn(new BigDecimal("2.0"));
        when(result.getString("module_type")).thenReturn("ISSUE");
        when(result.getString("business_no")).thenReturn("BUG-001");
        when(result.getString("business_name")).thenReturn("关联工单");
        when(result.getBoolean("business_readable")).thenReturn(visible);
        when(result.getObject("create_time", LocalDateTime.class)).thenReturn(NOW);
        when(result.getObject("update_time", LocalDateTime.class)).thenReturn(NOW);

        var row = PerformanceAdjustmentMapper.readRow(result, 0);
        assertThat(row.performanceDeduction()).isEqualTo(new BigDecimal(deduction));
        assertThat(row.scoreAfterAdjustment()).isEqualTo(new BigDecimal(scoreAfter));
        assertThat(row.businessReadable()).isEqualTo(visible);
        assertThat(row.businessName()).isEqualTo(visible ? "关联工单" : null);
        assertThat(row.businessNo()).isEqualTo("BUG-001");
    }

    private void allowRecipient(long id, boolean enabled) {
        when(permissions.effectiveScope(ACTOR, ADJUSTMENT_MODULE)).thenReturn("DEPT_ONLY");
        when(permissions.accessibleDepartmentIds(ACTOR.id(), "DEPT_ONLY")).thenReturn(List.of(1L));
        when(mapper.personInScope(eq(id), any())).thenReturn(Optional.of(enabled));
    }

    private void allowIssue() {
        when(permissions.hasAction(ACTOR, "ISSUE", "VIEW")).thenReturn(true);
    }

    private static AdjustmentWrite write(ModuleType module, Long business, long user, Long version) {
        return new AdjustmentWrite("2026-11", module, business, user, new BigDecimal("2.00"), "验收说明", version, null);
    }

    private static OwnerCandidate owner(long id) {
        return new OwnerCandidate(id, "责任人", "rd", "研发部门");
    }

    private static DuplicateKeyException duplicate(String key) {
        return new DuplicateKeyException("duplicate", new SQLIntegrityConstraintViolationException(
                "Duplicate entry '202611-OTHER-12-0' for key '" + key + "'", "23000", 1062));
    }

    private static void assertProblem(Runnable operation, HttpStatus status, String code) {
        assertThatThrownBy(operation::run).isInstanceOfSatisfying(ApiException.class, error -> {
            assertThat(error.status()).isEqualTo(status);
            assertThat(error.errorCode()).isEqualTo(code);
        });
    }
}
