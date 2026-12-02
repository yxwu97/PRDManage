package com.prdmanage.module.performance;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.LocalDate;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class PerformanceScorerTest {

    @ParameterizedTest
    @CsvSource({
            "0,0,0,0.0,0.0,0.0,30.0",
            "30,1,0,0.0,5.0,0.0,35.0",
            "34,1,0,0.0,5.0,0.0,35.0",
            "35,1,0,0.0,5.0,1.0,36.0",
            "54,1,0,0.0,5.0,4.0,39.0",
            "55,1,0,0.0,5.0,5.0,40.0",
            "60,1,0,0.0,5.0,5.0,40.0",
            "35,1,7,3.5,0.0,1.0,27.5",
            "35,1,100,50.0,0.0,1.0,0.0"
    })
    void appliesScoringBoundaries(int applied, int completed, long overdueDays, String deduction, String punctual,
                                String application, String score) {
        var result = PerformanceScorer.calculate(applied, completed, overdueDays);
        assertThat(result.baseScore().toPlainString()).isEqualTo("30.0");
        assertThat(result.overdueDeduction().toPlainString()).isEqualTo(deduction);
        assertThat(result.noOverdueBonus().toPlainString()).isEqualTo(punctual);
        assertThat(result.applicationBonus().toPlainString()).isEqualTo(application);
        assertThat(result.score().toPlainString()).isEqualTo(score);
    }

    @Test
    void usesBusinessDayOnlyInCurrentMonthAndRejectsInvalidMonths() {
        LocalDate today = LocalDate.of(2026, 11, 15);
        var current = PerformanceTypes.Period.of(null, today);
        assertThat(current.month()).isEqualTo("2026-11");
        assertThat(current.monthEnd()).isEqualTo(LocalDate.of(2026, 11, 30));
        assertThat(current.statEndDate()).isEqualTo(today);
        var history = PerformanceTypes.Period.of("2024-02", today);
        assertThat(history.statEndDate()).isEqualTo(LocalDate.of(2024, 2, 29));
        assertThatThrownBy(() -> PerformanceTypes.Period.of("2026-13", today)).hasMessageContaining("YYYY-MM");
        assertThatThrownBy(() -> PerformanceTypes.Period.of("2026-2", today)).hasMessageContaining("YYYY-MM");
    }
}
