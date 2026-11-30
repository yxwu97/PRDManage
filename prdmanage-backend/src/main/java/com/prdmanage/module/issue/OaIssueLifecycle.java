package com.prdmanage.module.issue;

import static com.prdmanage.module.issue.IssueTypes.Status.*;

import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.prdmanage.module.issue.IssueMapper.Stored;
import com.prdmanage.module.issue.IssueTypes.Status;
import com.prdmanage.module.issue.OaIssueBatch.Item;
import java.time.LocalDate;
import java.util.Objects;

record OaIssueLifecycle(Status status, LocalDate actualCompletionDate, LocalDate resolvedOn,
                        boolean syncOwners, boolean conflict) {
    static final OaIssueLifecycle INITIAL = new OaIssueLifecycle(UNASSIGNED, null, null, false, false);

    static OaIssueLifecycle evaluate(Item item, Stored before) {
        return evaluate(item, before, false);
    }

    static OaIssueLifecycle evaluate(Item item, Stored before, boolean historicalClosed) {
        var archive = item.date("GUIDRQ");
        var actual = item.date("SHIJWCRQ");
        var engineers = item.engineers();
        boolean unarchived = "未归档".equals(item.text("LIUCZT").value());
        boolean protect = before != null && before.status() == CLOSED && historicalClosed;
        if (protect && (archive.value() == null || unarchived(item))) {
            boolean conflict = archive.invalid() || actual.invalid() || engineers.invalid() || contradictoryArchive(item);
            return new OaIssueLifecycle(CLOSED, before.actualCompletionDate(), before.resolvedOn(), false, conflict);
        }
        if (archive.value() != null && !unarchived) {
            return new OaIssueLifecycle(CLOSED, archive.value(),
                    before == null ? actual.value() : before.resolvedOn(), true, engineers.invalid());
        }
        if (actual.value() != null && (unarchived || !archive.present())) {
            return new OaIssueLifecycle(RESOLVED, null, actual.value(), true, engineers.invalid() || archive.present());
        }
        boolean invalidDate = archive.invalid() || actual.invalid();
        if (!invalidDate && !engineers.names().isEmpty()) {
            return new OaIssueLifecycle(IN_PROGRESS, null, null, true, engineers.invalid());
        }
        boolean conflict = invalidDate || engineers.invalid();
        return new OaIssueLifecycle(before == null ? UNASSIGNED : before.status(),
                before == null ? null : before.actualCompletionDate(),
                before == null ? null : before.resolvedOn(), false, conflict);
    }

    static boolean contradictoryArchive(Item item) {
        return unarchived(item) && item.date("GUIDRQ").present();
    }

    private static boolean unarchived(Item item) {
        return item.values("LIUCZT").stream().anyMatch(value -> "未归档".equals(value.strip()));
    }

    boolean changed(Stored before) {
        if (before == null) return status != UNASSIGNED || actualCompletionDate != null || resolvedOn != null;
        return status != before.status() || !Objects.equals(actualCompletionDate, before.actualCompletionDate())
                || !Objects.equals(resolvedOn, before.resolvedOn());
    }

    ObjectNode audit(long runId, Stored before) {
        if (!changed(before)) return null;
        return JsonNodeFactory.instance.objectNode()
                .put("runId", Long.toString(runId))
                .put("statusBefore", before == null ? null : before.status().name())
                .put("statusAfter", status.name())
                .put("actualCompletionDateBefore", before == null ? null : dateText(before.actualCompletionDate()))
                .put("actualCompletionDateAfter", dateText(actualCompletionDate))
                .put("resolvedOnBefore", before == null ? null : dateText(before.resolvedOn()))
                .put("resolvedOnAfter", dateText(resolvedOn));
    }

    private static String dateText(LocalDate date) {
        return date == null ? null : date.toString();
    }
}
