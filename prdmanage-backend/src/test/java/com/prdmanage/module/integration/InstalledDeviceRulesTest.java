package com.prdmanage.module.integration;

import static com.prdmanage.module.integration.IntegrationTypes.WarrantyUnit.DAY;
import static com.prdmanage.module.integration.IntegrationTypes.WarrantyUnit.MONTH;
import static com.prdmanage.module.integration.IntegrationTypes.WarrantyUnit.YEAR;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.prdmanage.common.ApiException;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;

class InstalledDeviceRulesTest {
    @Test
    void calendarWarrantyClampsToTheTargetMonthBeforeSubtractingOneDay() {
        var january31 = LocalDate.of(2024, 1, 31);
        assertThat(WarrantyDates.expiresOn(january31, 1, DAY)).isEqualTo("2024-01-31");
        assertThat(WarrantyDates.expiresOn(january31, 1, MONTH)).isEqualTo("2024-02-28");
        assertThat(WarrantyDates.expiresOn(january31.plusYears(1), 1, null)).isEqualTo("2025-02-27");
        assertThat(WarrantyDates.expiresOn(LocalDate.of(2024, 2, 29), 1, YEAR)).isEqualTo("2025-02-27");
    }

    @Test
    void missingWarrantyInputsAndOutOfRangeExpiriesAreHandled() {
        assertThat(WarrantyDates.expiresOn(null, 1, MONTH)).isNull();
        assertThat(WarrantyDates.expiresOn(LocalDate.of(2024, 1, 31), null, MONTH)).isNull();
        assertThatThrownBy(() -> WarrantyDates.expiresOn(LocalDate.of(9999, 12, 31), 2, DAY))
                .isInstanceOf(ApiException.class);
    }

    @Test
    void ipNormalizationPreservesFirstOccurrenceAcrossCommaFormats() {
        assertThat(DeviceAddresses.normalize("010.000.000.001， 2001:DB8::1,10.0.0.1,2001:db8:0:0:0:0:0:1"))
                .containsExactly("10.0.0.1", "2001:db8:0:0:0:0:0:1");
        assertThat(DeviceAddresses.normalize(null)).isEmpty();
        assertThatThrownBy(() -> DeviceAddresses.normalize("256.0.0.1")).isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> DeviceAddresses.normalize("localhost")).isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> DeviceAddresses.normalize("fe80::1%en0")).isInstanceOf(ApiException.class);
    }
}
