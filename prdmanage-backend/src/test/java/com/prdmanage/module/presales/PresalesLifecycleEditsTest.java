package com.prdmanage.module.presales;

import static com.prdmanage.module.presales.PresalesTypes.Status.*;
import static org.assertj.core.api.Assertions.assertThat;

import com.prdmanage.module.presales.PresalesMapper.Stored;
import com.prdmanage.module.presales.PresalesTypes.Status;
import java.time.LocalDate;
import java.time.LocalDateTime;
import org.junit.jupiter.api.Test;

class PresalesLifecycleEditsTest {
    private static final long ACTOR = 32L;
    private static final LocalDate DAY = LocalDate.of(2026, 11, 29);
    private static final LocalDateTime UTC = LocalDateTime.of(2026, 11, 28, 17, 0);
    private static final LocalDate OLD = DAY.minusDays(1);
    private static final LocalDateTime OLD_UTC = UTC.minusDays(1);

    @Test
    void recordsAssignmentDayAndTimestampAndRefreshesThemOnReassignment() {
        var assigned = change(row(UNASSIGNED), IN_PROGRESS, null, true);
        var reassigned = change(row(IN_PROGRESS), IN_PROGRESS, null, true);

        assertThat(assigned.assignment()).isEqualTo(new PresalesLifecycleEdits.Assignment(ACTOR, DAY, UTC));
        assertThat(reassigned.assignment()).isEqualTo(assigned.assignment());
        assertThat(change(row(IN_PROGRESS), IN_PROGRESS, null, false).assignment().on()).isEqualTo(OLD);
    }

    @Test
    void recordsResolutionAndClosingHandlersAndRetainsPreviousResolution() {
        var resolved = change(row(IN_PROGRESS), RESOLVED, DAY, false);
        var closed = change(row(RESOLVED), CLOSED, DAY, false);

        assertThat(resolved.resolution()).isEqualTo(new PresalesLifecycleEdits.Resolution(ACTOR, DAY, UTC));
        assertThat(closed.resolution()).isEqualTo(new PresalesLifecycleEdits.Resolution(16L, OLD, OLD_UTC));
        assertThat(closed.closure()).isEqualTo(new PresalesLifecycleEdits.Closure(ACTOR, DAY));
        assertThat(closed.actualCompletionDate()).isEqualTo(DAY);
    }

    @Test
    void reopeningClearsActualDateAndTerminalHandlers() {
        for (var terminal : new Status[]{RESOLVED, CLOSED}) {
            var reopened = change(row(terminal), IN_PROGRESS, OLD, false);

            assertThat(reopened.actualCompletionDate()).isNull();
            assertThat(reopened.resolution().by()).isNull();
            assertThat(reopened.resolution().on()).isNull();
            assertThat(reopened.resolution().at()).isNull();
            assertThat(reopened.closure().by()).isNull();
            assertThat(reopened.assignment().on()).isEqualTo(OLD);
        }
        assertThat(change(row(CLOSED), UNASSIGNED, OLD, false).assignment().on()).isNull();
    }

    private static PresalesLifecycleEdits change(Stored before, Status after, LocalDate actual, boolean ownersChanged) {
        return PresalesLifecycleEdits.change(before, after, actual, ownersChanged, ACTOR, DAY, UTC);
    }

    private static Stored row(Status status) {
        boolean assigned = status != UNASSIGNED;
        boolean resolved = status == RESOLVED || status == CLOSED;
        return new Stored(1, "SUP-000001", "售前测试", status, null, null, null, null,
                null, null, null, null, ACTOR, OLD, "<p>客户需求描述</p>", null, null, null,
                assigned ? 15L : null, assigned ? OLD : null, assigned ? OLD_UTC : null, null, null, resolved ? OLD : null,
                resolved ? 16L : null, resolved ? OLD : null, resolved ? OLD_UTC : null,
                status == CLOSED ? 17L : null, status == CLOSED ? OLD : null, OLD_UTC, 1);
    }
}
