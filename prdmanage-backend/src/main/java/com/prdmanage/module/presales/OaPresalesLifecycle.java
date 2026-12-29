package com.prdmanage.module.presales;

import static com.prdmanage.module.presales.PresalesTypes.Status.*;

import com.prdmanage.module.presales.OaPresalesBatch.Item;
import com.prdmanage.module.presales.OaPresalesBatch.State;
import com.prdmanage.module.presales.OaPresalesSourceMapper.Source;
import com.prdmanage.module.presales.PresalesMapper.Stored;
import com.prdmanage.module.presales.PresalesTypes.Status;
import java.time.LocalDate;

record OaPresalesLifecycle(Status status, LocalDate actualCompletionDate, boolean conflict) {
    static boolean historicallyClosed(Stored before, Source source) {
        return before != null && before.status() == CLOSED && source != null && source.mapping().historicalClosed();
    }

    static OaPresalesLifecycle historical(Item item, Stored before) {
        var archiveDate = item.date("GUIDRQ");
        var archiveStatus = item.archiveStatus();
        boolean unarchived = item.values("LIUCZT").contains("未归档");
        if (archiveDate.value() != null && !unarchived) {
            return new OaPresalesLifecycle(CLOSED, archiveDate.value(), !"已归档".equals(archiveStatus.value()));
        }
        boolean conflict = !unarchived || archiveStatus.invalid() || archiveDate.state() != State.EMPTY;
        return new OaPresalesLifecycle(CLOSED, before.actualCompletionDate(), conflict);
    }

    static OaPresalesLifecycle evaluate(Item item, Stored before, boolean resolvedOwners) {
        return evaluate(item, before == null ? null : before.status(),
                before == null ? null : before.actualCompletionDate(), resolvedOwners);
    }

    static OaPresalesLifecycle evaluate(Item item, Status previous, LocalDate actualDate, boolean resolvedOwners) {
        var archiveDate = item.date("GUIDRQ");
        var archiveStatus = item.archiveStatus();
        boolean archived = "已归档".equals(archiveStatus.value());
        boolean unarchived = "未归档".equals(archiveStatus.value());
        if (!item.legacy()) {
            var actual = item.date("SHIJIWCSJ");
            boolean conflict = archiveDate.invalid() || archiveStatus.invalid() || actual.invalid()
                    || unarchived && archiveDate.value() != null || archived && archiveDate.value() == null;
            Status current = previous != null ? previous : resolvedOwners ? IN_PROGRESS : UNASSIGNED;
            if (!conflict && archiveDate.value() != null) current = CLOSED;
            else if (current == UNASSIGNED && resolvedOwners) current = IN_PROGRESS;
            if (actualDate != null && actual.value() != null && !actualDate.equals(actual.value())) conflict = true;
            return new OaPresalesLifecycle(current, actualDate == null ? actual.value() : actualDate, conflict);
        }
        if (archiveDate.value() != null) return new OaPresalesLifecycle(CLOSED, archiveDate.value(), !archived);
        boolean invalid = archiveDate.invalid() || !unarchived;
        if (!invalid && resolvedOwners) return new OaPresalesLifecycle(IN_PROGRESS, null, false);
        Status status = previous == null ? resolvedOwners ? IN_PROGRESS : UNASSIGNED : previous;
        return new OaPresalesLifecycle(status, actualDate, invalid);
    }
}
