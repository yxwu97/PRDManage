package com.prdmanage.module.integration;

import static com.prdmanage.module.integration.IntegrationTypes.WarrantyUnit;

import java.time.DateTimeException;
import java.time.LocalDate;

final class WarrantyDates {
    private WarrantyDates() {}

    static LocalDate expiresOn(LocalDate acceptance, Integer duration, WarrantyUnit unit) {
        if (acceptance == null || duration == null) return null;
        try {
            var end = switch (unit == null ? WarrantyUnit.MONTH : unit) {
                case DAY -> acceptance.plusDays(duration);
                case MONTH -> acceptance.plusMonths(duration);
                case YEAR -> acceptance.plusYears(duration);
            };
            LocalDate expiry = end.minusDays(1);
            databaseDate(expiry, "warrantyDuration");
            return expiry;
        } catch (DateTimeException | ArithmeticException failure) {
            throw IntegrationChecks.field("warrantyDuration", "质保到期日超出日期范围");
        }
    }

    static void databaseDate(LocalDate input, String field) {
        if (input != null && (input.getYear() < 1000 || input.getYear() > 9999)) {
            throw IntegrationChecks.field(field, "日期须在 1000 年至 9999 年之间");
        }
    }
}
