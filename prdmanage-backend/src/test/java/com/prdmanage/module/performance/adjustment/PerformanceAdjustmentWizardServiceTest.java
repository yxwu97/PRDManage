package com.prdmanage.module.performance.adjustment;

import com.prdmanage.module.performance.review.LegacyPeriodPolicy;
import com.prdmanage.module.performance.review.LegacyReviewReader;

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
import com.prdmanage.module.access.ObjectScopePolicy.SqlScope;
import com.prdmanage.module.access.TargetType;
import com.prdmanage.module.performance.PerformanceEvaluationRules.AssessmentPeriod;
import com.prdmanage.module.performance.adjustment.PerformanceAdjustmentWizardMapper.AdjustmentTotals;
import com.prdmanage.module.performance.adjustment.PerformanceAdjustmentWizardMapper.BusinessInfo;
import com.prdmanage.module.performance.adjustment.PerformanceAdjustmentWizardMapper.PersonInfo;
import com.prdmanage.module.system.SystemChecks;
import com.prdmanage.module.system.permission.PermissionService;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.http.HttpStatus;

class PerformanceAdjustmentWizardServiceTest {
    private static final LocalDate TODAY = LocalDate.parse("2026-11-15");
    private static final CurrentUser ACTOR = new CurrentUser(5L, "manager", "主管", false);
    private static final long RECIPIENT = 7L;
    private static final long OUTSIDE = 8L;
    private static final long BUSINESS = 23L;
    private static final SqlScope PEOPLE = new SqlScope("u.department_id IN (:performanceDepartmentIds)",
            Map.of("performanceDepartmentIds", List.of(11L)));

    private final PermissionService permissions = mock(PermissionService.class);
    private final ObjectAccessService access = mock(ObjectAccessService.class);
    private final BusinessClock clock = mock(BusinessClock.class);
    private final PerformanceAdjustmentWizardMapper mapper = mock(PerformanceAdjustmentWizardMapper.class);
    private final PerformanceAdjustmentMapper adjustments = mock(PerformanceAdjustmentMapper.class);
    private final PerformanceAdjustmentService scope = new PerformanceAdjustmentService(adjustments, permissions,
            access, null, null, clock, mock(LegacyPeriodPolicy.class), mock(LegacyReviewReader.class));
    private final PerformanceAdjustmentWizardService wizard =
            new PerformanceAdjustmentWizardService(mapper, adjustments, scope, clock);

    @BeforeEach
    void scope() {
        when(clock.businessDate()).thenReturn(TODAY);
        when(permissions.effectiveScope(ACTOR, ADJUSTMENT_MODULE)).thenReturn("DEPT_ONLY");
        when(permissions.accessibleDepartmentIds(ACTOR.id(), "DEPT_ONLY")).thenReturn(List.of(11L));
        when(adjustments.personInScope(RECIPIENT, PEOPLE)).thenReturn(Optional.of(true));
    }

    @Test
    void returnsWholeMonthTotalsWithDifferentPageItems() {
        var score = new BigDecimal("13.5");
        var row = mock(AdjustmentRow.class);
        when(mapper.userMonth("202611", RECIPIENT)).thenReturn(new AdjustmentTotals(score, 12));
        when(adjustments.userMonthRows(eq("202611"), eq(RECIPIENT), any(), eq(TODAY), eq(SystemChecks.page(1, 10))))
                .thenReturn(Collections.nCopies(10, row));
        when(adjustments.userMonthRows(eq("202611"), eq(RECIPIENT), any(), eq(TODAY), eq(SystemChecks.page(2, 10))))
                .thenReturn(Collections.nCopies(2, row));

        var first = wizard.userMonth(ACTOR, "202611", RECIPIENT, 1, 10);
        var second = wizard.userMonth(ACTOR, "2026-11", RECIPIENT, 2, 10);
        assertThat(first.totalAdjustmentScore()).isEqualTo(second.totalAdjustmentScore()).isEqualTo(score);
        assertThat(first.totalCount()).isEqualTo(second.totalCount()).isEqualTo(12);
        assertThat(first.page().items()).hasSize(10);
        assertThat(second.page().items()).hasSize(2);
        assertThat(second.page().total()).isEqualTo(12);
    }

    @ParameterizedTest
    @CsvSource({"ISSUE,OVERDUE,t_issue_participant,DATEDIFF",
            "ISSUE,COMPLETED,t_issue_participant,actual_completion_date <= :statEndDate",
            "PRESALES_SUPPORT,OVERDUE,t_presales_support_participant,DATEDIFF",
            "PRESALES_SUPPORT,COMPLETED,t_presales_support_participant,BETWEEN :monthStart AND :statEndDate",
            "PRESALES_SUPPORT,ALL,t_presales_support_participant,TRUE",
            "RD_PROJECT,OVERDUE,t_rd_project_member,>target.planned_end_date",
            "RD_PROJECT,COMPLETED,t_rd_project_member,actual_end_date BETWEEN :monthStart AND :statEndDate",
            "RD_PROJECT,ALL,t_rd_project_member,TRUE"})
    void appliesCategoryAndObjectScopeToRelatedCandidates(ModuleType module, CandidateCategory category,
                                                          String membership, String criterion) {
        var restriction = new SqlScope("target.id=:visible", Map.of("visible", 23L));
        when(permissions.hasAction(ACTOR, module.name(), "VIEW")).thenReturn(true);
        when(access.scope(ACTOR, module.targetType, "target")).thenReturn(restriction);
        var query = new WizardQuery("2026-11", module, RECIPIENT, category, "关键词", 1, 10);

        wizard.candidates(ACTOR, query);

        verify(mapper).candidates(query, AssessmentPeriod.of("2026-11", TODAY), restriction, SystemChecks.page(1, 10));
        assertThat(PerformanceAdjustmentWizardMapper.candidateFilter(module, category, restriction.predicate()))
                .contains("target.id=:visible", membership, criterion, ":userId", "LIKE :q");
    }

    @Test
    void rejectsAllIssueCandidatesAndHistoricalSinglePersonOrMonthFilters() {
        var query = new WizardQuery("2026-11", ModuleType.ISSUE, RECIPIENT, CandidateCategory.ALL, null, 1, 10);
        assertProblem(() -> wizard.candidates(ACTOR, query), HttpStatus.UNPROCESSABLE_ENTITY, "VALIDATION_FAILED");
        assertProblem(() -> history(BusinessHistoryMode.HISTORICAL, null, "7"),
                HttpStatus.UNPROCESSABLE_ENTITY, "VALIDATION_FAILED");
        assertProblem(() -> history(BusinessHistoryMode.HISTORICAL, "202611", null),
                HttpStatus.UNPROCESSABLE_ENTITY, "VALIDATION_FAILED");
        assertProblem(() -> history(BusinessHistoryMode.HISTORICAL, null, ""),
                HttpStatus.UNPROCESSABLE_ENTITY, "VALIDATION_FAILED");
        verifyNoInteractions(mapper, access);
    }

    @Test
    void countsHiddenHistoricalRowsButReturnsOnlyTheAuthorizedHistory() {
        allowIssue();
        var score = new BigDecimal("3.4");
        var row = mock(AdjustmentRow.class);
        when(mapper.businessTotals(ModuleType.ISSUE, BUSINESS)).thenReturn(new AdjustmentTotals(score, 2));
        when(adjustments.businessHistory(eq(ModuleType.ISSUE), eq(BUSINESS), eq(PEOPLE), any(), eq(TODAY)))
                .thenReturn(List.of(row));

        var history = history(BusinessHistoryMode.HISTORICAL, null, null);

        assertThat(history.mode()).isEqualTo(BusinessHistoryMode.HISTORICAL);
        assertThat(history.totalScore()).isEqualTo(score);
        assertThat(history.totalCount()).isEqualTo(2);
        assertThat(history.hiddenCount()).isEqualTo(1);
        assertThat(history.items()).containsExactly(row);
    }

    @Test
    void protectsOutOfScopePeopleBeforeReadingBusinessMetadataOrAdjustments() {
        var query = new WizardQuery("2026-11", ModuleType.ISSUE, OUTSIDE, CandidateCategory.OVERDUE, null, 1, 10);
        var lookup = new AdjustmentKey("202611", ModuleType.ISSUE, OUTSIDE, BUSINESS);
        assertProblem(() -> wizard.userMonth(ACTOR, "202611", OUTSIDE, 1, 10), HttpStatus.FORBIDDEN, "OPERATION_FORBIDDEN");
        assertProblem(() -> wizard.candidates(ACTOR, query), HttpStatus.FORBIDDEN, "OPERATION_FORBIDDEN");
        assertProblem(() -> wizard.lookup(ACTOR, lookup), HttpStatus.FORBIDDEN, "OPERATION_FORBIDDEN");
        assertProblem(() -> history(BusinessHistoryMode.CURRENT_MONTH, "202611", "8"),
                HttpStatus.FORBIDDEN, "OPERATION_FORBIDDEN");
        verifyNoInteractions(mapper, access);
        verify(adjustments, times(4)).personInScope(OUTSIDE, PEOPLE);
        verifyNoMoreInteractions(adjustments);
    }

    @Test
    void requiresBothCurrentMonthFiltersAndBusinessReadability() {
        assertProblem(() -> history(BusinessHistoryMode.CURRENT_MONTH, "202611", null),
                HttpStatus.UNPROCESSABLE_ENTITY, "VALIDATION_FAILED");
        assertProblem(() -> history(BusinessHistoryMode.CURRENT_MONTH, null, "7"),
                HttpStatus.UNPROCESSABLE_ENTITY, "VALIDATION_FAILED");
        assertProblem(() -> history(BusinessHistoryMode.CURRENT_MONTH, "202611", "7"),
                HttpStatus.NOT_FOUND, "RESOURCE_NOT_FOUND");
        verifyNoInteractions(mapper, access);
    }

    @Test
    void reusesTheExactTupleForCurrentHistoryAndLookup() {
        allowIssue();
        when(mapper.person(RECIPIENT)).thenReturn(new PersonInfo("人员甲", "U007"));
        var score = new BigDecimal("-2.0");
        var row = mock(AdjustmentRow.class);
        when(row.adjustmentScore()).thenReturn(score);
        when(row.performanceDeduction()).thenReturn(new BigDecimal("-1.5"));
        var key = new AdjustmentKey("202611", ModuleType.ISSUE, RECIPIENT, BUSINESS);
        when(adjustments.findTuple(eq(key), any(), eq(TODAY))).thenReturn(Optional.of(row));

        var history = history(BusinessHistoryMode.CURRENT_MONTH, "2026-11", "7");
        assertThat(history.mode()).isEqualTo(BusinessHistoryMode.CURRENT_MONTH);
        assertThat(history.totalScore()).isEqualTo(score);
        assertThat(history.items()).containsExactly(row);
        assertThat(history.hiddenCount()).isZero();
        var lookup = wizard.lookup(ACTOR, key);
        assertThat(lookup.existing().row()).isSameAs(row);
        assertThat(lookup.existing().attachments()).isEmpty();
        assertThat(lookup.performanceDeduction()).isEqualTo(new BigDecimal("-1.5"));
        verify(mapper, never()).businessTotals(any(), anyLong());
    }

    private void allowIssue() {
        when(permissions.hasAction(ACTOR, "ISSUE", "VIEW")).thenReturn(true);
        when(access.scope(ACTOR, TargetType.ISSUE, "i")).thenReturn(new SqlScope("1=1", Map.of()));
        when(mapper.business(ModuleType.ISSUE, BUSINESS)).thenReturn(new BusinessInfo("ISSUE-23", "测试工单"));
    }

    private BusinessAdjustmentHistory history(BusinessHistoryMode mode, String month, String user) {
        return wizard.businessHistory(ACTOR, mode, ModuleType.ISSUE, BUSINESS, month, user);
    }

    private static void assertProblem(Runnable operation, HttpStatus status, String code) {
        assertThatThrownBy(operation::run).isInstanceOfSatisfying(ApiException.class, error -> {
            assertThat(error.status()).isEqualTo(status);
            assertThat(error.errorCode()).isEqualTo(code);
        });
    }
}
