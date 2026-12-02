package com.prdmanage.module.performance;

import java.math.BigDecimal;

final class PerformanceScorer {

    private static final BigDecimal ZERO = new BigDecimal("0.0");
    private static final BigDecimal BASE = new BigDecimal("30.0");
    private static final BigDecimal DAILY_DEDUCTION = new BigDecimal("0.5");
    private static final BigDecimal NO_OVERDUE_BONUS = new BigDecimal("5.0");

    private PerformanceScorer() {
    }

    static Score calculate(int applied, int completed, long overdueDays) {
        BigDecimal deduction = deduction(overdueDays);
        BigDecimal punctual = completed > 0 && overdueDays == 0 ? NO_OVERDUE_BONUS : ZERO;
        int applicationSteps = Math.min(5, Math.max(0, (applied - 30) / 5));
        BigDecimal applicationBonus = BigDecimal.valueOf(applicationSteps).setScale(1);
        BigDecimal score = BASE.subtract(deduction).add(punctual).add(applicationBonus).max(ZERO);
        return new Score(BASE, deduction, punctual, applicationBonus, score);
    }

    static BigDecimal deduction(long overdueDays) {
        return DAILY_DEDUCTION.multiply(BigDecimal.valueOf(overdueDays));
    }

    record Score(BigDecimal baseScore, BigDecimal overdueDeduction, BigDecimal noOverdueBonus,
                 BigDecimal applicationBonus, BigDecimal score) {
    }
}
