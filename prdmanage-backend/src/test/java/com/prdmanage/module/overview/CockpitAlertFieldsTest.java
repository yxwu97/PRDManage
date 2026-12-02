package com.prdmanage.module.overview;

import static org.assertj.core.api.Assertions.assertThat;

import com.prdmanage.module.overview.OverviewTypes.AlertRow;
import com.prdmanage.module.overview.OverviewTypes.Owner;
import com.prdmanage.module.overview.OverviewTypes.ProjectType;
import java.time.LocalDate;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

class CockpitAlertFieldsTest {
    private static final LocalDate DUE = LocalDate.of(2026, 11, 20);
    private static final LocalDate PROPOSED = DUE.minusDays(5);
    private static final LocalDate REQUIRED = DUE.plusDays(1);

    @ParameterizedTest
    @MethodSource("alertFields")
    void preservesApplicableFieldsAndNulls(String category, String objectType, String priority, String status,
                                           LocalDate proposed, LocalDate expected, LocalDate required) {
        List<Owner> owners = List.of(new Owner(12L, "验收人员", "TEST"));
        var row = new AlertRow(category, objectType, 1L, "TEST", "预警样本", ProjectType.RD_PROJECT, 2L,
                "验收项目", DUE, 12L, null, null, false, priority, status, proposed, expected, required);

        var alert = row.alert(owners);

        assertThat(alert.priorityLabel()).isEqualTo(priority);
        assertThat(alert.status()).isEqualTo(status);
        assertThat(alert.proposedOn()).isEqualTo(proposed);
        assertThat(alert.expectedCompletionDate()).isEqualTo(expected);
        assertThat(alert.requiredCompletionDate()).isEqualTo(required);
        assertThat(alert.dueDate()).isEqualTo(DUE);
        assertThat(alert.owners()).isEqualTo(owners);
    }

    private static Stream<Arguments> alertFields() {
        return Stream.of(
                Arguments.of("OVERDUE", "ISSUE", "高", "IN_PROGRESS", PROPOSED, DUE, REQUIRED),
                Arguments.of("OVERDUE", "RD_TASK", "高", "IN_PROGRESS", null, DUE, null),
                Arguments.of("OVERDUE", "RD_PROJECT", null, "IN_PROGRESS", null, DUE, null),
                Arguments.of("OVERDUE", "RD_TASK_PACKAGE", null, null, null, null, DUE),
                Arguments.of("OVERDUE", "INTEGRATION_TASK", null, "NOT_STARTED", null, DUE, null),
                Arguments.of("WARRANTY_90", "INTEGRATION_PROJECT", null, "ACCEPTED", null, null, null));
    }
}
