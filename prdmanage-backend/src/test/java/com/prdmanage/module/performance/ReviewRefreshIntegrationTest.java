package com.prdmanage.module.performance;

import com.prdmanage.common.BusinessClock;
import com.prdmanage.module.performance.review.*;
import java.time.LocalDate;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.mock.mockito.SpyBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.test.annotation.DirtiesContext;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

@SpringBootTest(properties={"prdmanage.review.history-grants=9651001:2025-06:FIXTURE",
    "prdmanage.review.valid-tasks-from=2025-06","prdmanage.review.grants=9651001:CALCULATE"})
@EnabledIfEnvironmentVariable(named="PRD_PERFORMANCE_IT",matches="true")
@DirtiesContext
class ReviewRefreshIntegrationTest extends ReviewAdjustmentFixture {
    private static final LocalDate MONTH=LocalDate.of(2025,6,1);
    @TestConfiguration static class TestTime {
        @Bean @Primary MovableDate refreshClock() { return new MovableDate(); }
    }
    static class MovableDate extends BusinessClock {
        LocalDate day=MONTH;
        @Override public LocalDate businessDate() { return day; }
    }
    @Autowired MovableDate clock;
    @Autowired ReviewRefreshService refresh;
    @Autowired MonthlyReviewService monthly;
    @Autowired ReviewPeriodMapper periods;
    @Autowired ReviewRefreshMapper attempts;
    @Autowired ReviewRefreshLogMapper logs;
    @SpyBean ReviewInputService inputs;
    @SpyBean ReviewSheetMapper sheets;

    @Test void signatureAfterRulePreflightIsDetectedBeforePublication() {
        clock.day=MONTH;
        refresh.check();
        db.update("UPDATE t_review_cutover SET expected_from_month=? WHERE id=1",MONTH);
        doAnswer(call->{
            call.callRealMethod();
            db.update("UPDATE t_review_sheet SET self_confirmation='late' WHERE revision=1 AND month=? AND user_id=?",
                    MONTH,LEAD.id());
            return null;
        }).when(sheets).create(MONTH,2L,"2E");
        assertThat(refresh.check()).isFalse();
        assertThat(attempts.find(MONTH).reasonCode()).isEqualTo("RULE_PROTECTED");
        assertThat(periods.find(MONTH).orElseThrow().revision()).isOne();
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings={"self_confirmation","approval"})
    void ruleUpgradeProtectsEvenUnchangedScores(String field) {
        clock.day=MONTH;
        refresh.check();
        db.update("UPDATE t_review_sheet SET "+field+"='signed' WHERE month=? AND user_id=?",MONTH,LEAD.id());
        db.update("UPDATE t_review_cutover SET expected_from_month=? WHERE id=1",MONTH);
        refresh.check();
        refresh.check();
        assertThat(attempts.find(MONTH).state()).isEqualTo("BLOCKED");
        assertThat(attempts.find(MONTH).reasonCode()).isEqualTo("RULE_PROTECTED");
        var published=periods.find(MONTH).orElseThrow();
        assertThat(published.revision()).isOne();
        assertThat(published.ruleVersion()).isEqualTo("2");
        assertThat(db.queryForObject("SELECT COUNT(*) FROM t_review_sheet WHERE month=? AND revision>1",Long.class,MONTH)).isZero();
    }

    @Test void cutoverOnlyUpgradesEligiblePeriodsOnce() {
        clock.day=MONTH;
        refresh.check();
        db.update("UPDATE t_review_cutover SET expected_from_month=? WHERE id=1",MONTH);
        assertThat(refresh.check()).isTrue();
        assertThat(refresh.check()).isFalse();
        var published=periods.find(MONTH).orElseThrow();
        assertThat(published.revision()).isEqualTo(2);
        assertThat(published.ruleVersion()).isEqualTo("2E");
        assertThat(periods.find(MONTH.minusMonths(1)).orElseThrow().ruleVersion()).isEqualTo("1");
        assertThat(db.queryForList("SELECT DISTINCT rule_version FROM t_review_sheet WHERE month=? ORDER BY 1",String.class,MONTH))
                .containsExactly("2","2E");
        clock.day=MONTH.plusMonths(1);
        assertThat(refresh.check()).isTrue();
        assertThat(periods.find(clock.day).orElseThrow().ruleVersion()).isEqualTo("2E");
    }

    private void assign(Integer role) {
        db.update("""
            INSERT INTO t_review_assignment(user_id,effective_month,role_id,version,changed_by,changed_at)
            VALUES(?,?,?,2,?,UTC_TIMESTAMP(3))
            ON DUPLICATE KEY UPDATE role_id=VALUES(role_id),version=version+1
            """,LEAD.id(),MONTH,role,ADMIN.id());
        attempts.markRoleChange(MONTH);
    }

    @Test void emptyFirstMonthIsPublishedOnceAndUsesNoSheets() {
        clock.day=MONTH;
        assign(null);
        assertThat(refresh.check()).isTrue();
        assertThat(attempts.find(MONTH).publishedRevision()).isOne();
        assertThat(attempts.rolePending(MONTH)).isFalse();
        assertThat(db.queryForObject("SELECT COUNT(*) FROM t_review_sheet WHERE month=?",Integer.class,MONTH)).isZero();
        assertThat(refresh.check()).isFalse();
        assertThat(periods.find(MONTH).orElseThrow().revision()).isOne();
    }

    @Test void protectedExitRemainsBlockedUntilRoleInputChanges() {
        clock.day=MONTH;
        refresh.check();
        db.update("UPDATE t_review_sheet SET self_confirmation='signed' WHERE month=? AND user_id=?",MONTH,LEAD.id());
        assign(null);
        refresh.check();
        refresh.check();
        assertThat(attempts.find(MONTH).state()).isEqualTo("BLOCKED");
        assertThat(attempts.rolePending(MONTH)).isTrue();
        assertThat(logs.recent(MONTH)).extracting(ReviewRefreshLogMapper.Entry::outcome)
                .containsExactly("BLOCKED","PUBLISHED");
        assertThat(db.queryForObject("SELECT in_roster FROM t_review_member WHERE month=? AND user_id=?",
                Boolean.class,MONTH,LEAD.id())).isTrue();
        assign(-103);
        refresh.check();
        assertThat(logs.recent(MONTH)).extracting(ReviewRefreshLogMapper.Entry::outcome)
                .containsExactly("BLOCKED","BLOCKED","PUBLISHED");
        assign(-102);
        refresh.check();
        assertThat(attempts.rolePending(MONTH)).isFalse();
        assertThat(periods.find(MONTH).orElseThrow().revision()).isOne();
        assertThat(db.queryForObject("SELECT self_confirmation FROM t_review_sheet WHERE month=? AND user_id=?",
                String.class,MONTH,LEAD.id())).isEqualTo("signed");
    }

    @Test void roleOnlyChangesAreDetectedAndARevertedBatchOnlyAdvancesTheSequence() {
        clock.day=MONTH;
        refresh.check();
        assign(-103);
        assertThat(attempts.rolePending(MONTH)).isTrue();
        assertThat(attempts.find(MONTH).state()).isEqualTo("WAITING");
        refresh.check();
        assertThat(db.queryForObject("SELECT role_id FROM t_review_sheet WHERE month=? AND user_id=? AND revision=2",
                Integer.class,MONTH,LEAD.id())).isEqualTo(-103);
        assign(-104);
        assign(-103);
        refresh.check();
        assertThat(periods.find(MONTH).orElseThrow().revision()).isEqualTo(2);
        assertThat(attempts.rolePending(MONTH)).isFalse();
        assign(null);
        refresh.check();
        assertThat(periods.find(MONTH).orElseThrow().revision()).isEqualTo(3);
        assertThat(db.queryForObject("SELECT COUNT(*) FROM t_review_sheet WHERE month=? AND revision=3",Integer.class,MONTH)).isZero();
        refresh.check();
        assertThat(periods.find(MONTH).orElseThrow().revision()).isEqualTo(3);
        assign(-101);
        monthly.calculate(ADMIN,MONTH,Map.of("revision","3","requestId","manual-rejoin"));
        assertThat(attempts.rolePending(MONTH)).isFalse();
        assertThat(db.queryForObject("SELECT role_id FROM t_review_sheet WHERE month=? AND user_id=? AND revision=4",
                Integer.class,MONTH,LEAD.id())).isEqualTo(-101);
    }

    @Test void aNewRoleBatchInvalidatesRunningComparisonAndPreviouslyScheduledRetry() {
        clock.day=MONTH;
        refresh.check();
        var before=attempts.find(MONTH);
        doThrow(new IllegalStateException("simulated outage")).when(inputs).load(MONTH);
        refresh.check();
        assertThat(attempts.find(MONTH).retryAt()).isNotNull();
        assign(-101);
        assertThat(attempts.find(MONTH).retryAt()).isNull();
        assertThat(attempts.find(MONTH).lastSuccessAt()).isEqualTo(before.lastSuccessAt());
        doAnswer(call->{
            Object value=call.callRealMethod();
            assign(-104);
            assign(-103);
            return value;
        }).doCallRealMethod().when(inputs).load(MONTH);
        assertThat(refresh.check()).isTrue();
        assertThat(attempts.find(MONTH).state()).isEqualTo("WAITING");
        assertThat(attempts.rolePending(MONTH)).isTrue();
        assertThat(periods.find(MONTH).orElseThrow().revision()).isOne();
        refresh.check();
        assertThat(attempts.rolePending(MONTH)).isFalse();
        assertThat(db.queryForObject("SELECT role_id FROM t_review_sheet WHERE month=? AND user_id=? AND revision=2",
                Integer.class,MONTH,LEAD.id())).isEqualTo(-103);
    }

    @Test void anUnpublishedRoleChangeStaysWithItsOriginalMonth() {
        clock.day=MONTH;
        refresh.check();
        assign(-103);
        clock.day=MONTH.plusMonths(1);
        db.update("""
            INSERT INTO t_review_assignment(user_id,effective_month,role_id,version,changed_by,changed_at)
            VALUES(?,?,-104,3,?,UTC_TIMESTAMP(3))
            """,LEAD.id(),clock.day,ADMIN.id());
        refresh.check();
        assertThat(periods.find(MONTH).orElseThrow().revision()).isOne();
        assertThat(attempts.rolePending(MONTH)).isTrue();
        monthly.calculate(ADMIN,MONTH,Map.of("revision","1","requestId","after-rollover"));
        assertThat(attempts.rolePending(MONTH)).isFalse();
        assertThat(db.queryForObject("SELECT role_id FROM t_review_sheet WHERE month=? AND user_id=? AND revision=2",
                Integer.class,MONTH,LEAD.id())).isEqualTo(-103);
        assertThat(db.queryForObject("SELECT role_id FROM t_review_sheet WHERE month=? AND user_id=? AND revision=1",
                Integer.class,clock.day,LEAD.id())).isEqualTo(-104);
    }

    @Test void firstPublicationNoOpDayChangeAndManualWriteAreOrdered() throws Exception {
        clock.day=MONTH;
        refresh.check();
        assertThat(periods.find(MONTH).orElseThrow().revision()).isOne();
        assertThat(db.queryForObject("SELECT update_by FROM t_review_period WHERE month=?",Long.class,MONTH)).isNull();
        var status=read("/api/performance/reviews/2025-06/refresh-status");
        assertThat(status.path("live").path("state").asText()).isEqualTo("CURRENT");
        assertThat(status.path("live").path("publishedAt").isTextual()).isTrue();
        var list=read("/api/performance/reviews?month=2025-06");
        var adj=read("/api/performance/reviews/2025-06/adjustments");
        assertThat(list.path("revision")).isEqualTo(adj.path("revision")).isEqualTo(status.path("revision"));
        refresh.check();
        assertThat(periods.find(MONTH).orElseThrow().revision()).isOne();
        assertThat(db.queryForObject("SELECT COUNT(*) FROM t_review_refresh_log WHERE month=?",Integer.class,MONTH)).isOne();
        clock.day=MONTH.plusDays(1);
        refresh.check();
        var next=periods.find(MONTH).orElseThrow();
        assertThat(next.revision()).isEqualTo(2L);
        assertThat(next.cutoffDate()).isEqualTo(clock.day);
        long previous=attempts.find(MONTH).attemptSeq();
        monthly.calculate(ADMIN,MONTH,Map.of("revision","2","requestId","manual-live"));
        assertThat(attempts.find(MONTH).attemptSeq()).isGreaterThan(previous);
        refresh.check();
        assertThat(periods.find(MONTH).orElseThrow().revision()).isEqualTo(3L);
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings={"2025-06-14","2025-12-31"})
    void manualCandidateExpiresAtShanghaiMidnight(String date) {
        var start=LocalDate.parse(date);
        var month=start.withDayOfMonth(1);
        clock.day=start;
        refresh.check();
        var before=attempts.find(month);
        doAnswer(call->{
            call.callRealMethod();
            clock.day=start.plusDays(1);
            return null;
        }).when(inputs).verify(eq(start),anyString());
        org.assertj.core.api.Assertions.assertThatThrownBy(()->monthly.calculate(ADMIN,month,
                Map.of("revision","1","requestId","manual-obsolete")))
            .isInstanceOf(com.prdmanage.common.ApiException.class);
        assertThat(periods.find(month).orElseThrow().revision()).isOne();
        assertThat(attempts.find(month)).isEqualTo(before);
    }

    @Test void explicitHistoricalCalculationKeepsMonthEndCutoff() {
        clock.day=MONTH.plusMonths(1);
        monthly.calculate(ADMIN,MONTH,Map.of("requestId","history-after-rollover"));
        assertThat(periods.find(MONTH).orElseThrow().cutoffDate()).isEqualTo(clock.day.minusDays(1));
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(booleans={false,true})
    void recoveryUsesClaimContextEvenWhenPublishedDayDiffers(boolean previous) {
        clock.day=MONTH.plusDays(12);
        if (previous) {
            refresh.check();
            // The last known published marker is not the authority for the version being checked.
            db.update("UPDATE t_review_refresh SET published_revision=NULL WHERE month=?",MONTH);
        }
        clock.day=clock.day.plusDays(1);
        var cutoff=clock.day;
        doThrow(new AssertionError("simulated process exit")).when(inputs).load(cutoff);
        org.assertj.core.api.Assertions.assertThatThrownBy(refresh::check)
                .isInstanceOf(AssertionError.class).hasMessage("simulated process exit");
        assertThat(attempts.find(MONTH).state()).isEqualTo("RUNNING");
        clock.day=clock.day.plusDays(1);
        refresh.recover();
        refresh.recover();
        var failures=logs.recent(MONTH).stream().filter(e->"INTERRUPTED".equals(e.reasonCode())).toList();
        assertThat(failures).hasSize(1);
        var log=failures.get(0);
        assertThat(log.cutoffDate()).isEqualTo(cutoff);
        assertThat(log.ruleVersion()).isEqualTo("2");
        assertThat(log.oldRevision()).isEqualTo(previous?1L:null);
        assertThat(log.failureCount()).isOne();
    }

    @Test void inactiveCutoverNeverRunsAndInterruptedWorkIsRecoverable() {
        clock.day=MONTH;
        db.update("UPDATE t_review_cutover SET state='DISABLED' WHERE id=1");
        refresh.check();
        assertThat(periods.find(MONTH)).isEmpty();
        db.update("UPDATE t_review_cutover SET state='ACTIVE' WHERE id=1");
        refresh.check();
        // A crash occurs after the next claim commits, before it writes a terminal log row.
        db.update("UPDATE t_review_refresh SET attempt_seq=attempt_seq+1,state='RUNNING',attempt_cutoff=NULL,attempt_rule=NULL,attempt_old_revision=NULL WHERE month=?",MONTH);
        refresh.recover();
        refresh.recover();
        assertThat(db.queryForObject("""
                SELECT COUNT(*) FROM t_review_refresh_log WHERE month=? AND reason_code='INTERRUPTED'
                """,Integer.class,MONTH)).isOne();
        assertThat(attempts.find(MONTH).state()).isEqualTo("FAILED");
        refresh.check();
        assertThat(attempts.find(MONTH).state()).isEqualTo("CURRENT");
        assertThat(periods.find(MONTH).orElseThrow().revision()).isOne();
        clock.day=LocalDate.of(2026,1,1);
        refresh.check();
        assertThat(periods.find(MONTH).orElseThrow().revision()).isOne();
        assertThat(periods.find(clock.day).orElseThrow().revision()).isOne();
    }

    @Test void failedReadsRetainThePublishedRevisionAndMergeOnlyConsecutiveAttempts() {
        clock.day=MONTH;
        refresh.check();
        var current=attempts.find(MONTH);
        doThrow(new IllegalStateException("test-only simulated source failure")).when(inputs).load(MONTH);
        refresh.check();
        var failed=attempts.find(MONTH);
        assertThat(failed.reasonCode()).isEqualTo("REFRESH_FAILED");
        assertThat(failed.publishedRevision()).isEqualTo(current.publishedRevision());
        assertThat(failed.lastSuccessAt()).isEqualTo(current.lastSuccessAt());
        refresh.check();
        assertThat(attempts.find(MONTH).attemptSeq()).isEqualTo(failed.attemptSeq());
        allowRetry();
        refresh.check();
        assertThat(failureCounts()).containsExactly(2);
        assertThat(logs.recent(MONTH).getFirst().lastFailedAt()).isAfterOrEqualTo(failed.checkedAt());
        allowRetry();
        doCallRealMethod().when(inputs).load(MONTH);
        refresh.check();
        assertThat(attempts.find(MONTH).state()).isEqualTo("CURRENT");
        doThrow(new IllegalStateException("same failure after recovery")).when(inputs).load(MONTH);
        refresh.check();
        assertThat(failureCounts()).containsExactly(2,1);
        assertThat(periods.find(MONTH).orElseThrow().revision()).isOne();
    }

    @Test void obsoleteCheckDoesNotOverwriteConcurrentManualPublication() {
        clock.day=MONTH;
        refresh.check();
        var first=new java.util.concurrent.atomic.AtomicBoolean(true);
        doAnswer(call->{
            var snapshot=call.callRealMethod();
            if(first.getAndSet(false)) {
                monthly.calculate(ADMIN,MONTH,Map.of("revision","1","requestId","manual-during-refresh"));
                throw new IllegalStateException("obsolete failure");
            }
            return snapshot;
        }).when(inputs).load(MONTH);
        assertThat(refresh.check()).isTrue();
        assertThat(attempts.find(MONTH).publishedRevision()).isEqualTo(2L);
        assertThat(attempts.find(MONTH).state()).isEqualTo("CURRENT");
        assertThat(logs.recent(MONTH)).extracting(ReviewRefreshLogMapper.Entry::triggerKind)
            .containsExactly("CALCULATE","AUTO");
        assertThat(refresh.check()).isFalse();
    }

    private void allowRetry() {
        db.update("UPDATE t_review_refresh SET retry_at=NULL WHERE month=?",MONTH);
    }

    private java.util.List<Integer> failureCounts() {
        return db.queryForList("""
            SELECT failure_count FROM t_review_refresh_log WHERE month=? AND outcome='FAILED' ORDER BY attempt_seq
            """,Integer.class,MONTH);
    }
}
