package com.prdmanage.module.issue;

import static com.prdmanage.module.issue.IssueTypes.Status.*;

import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.prdmanage.module.issue.IssueMapper.Stored;
import com.prdmanage.module.issue.IssueTypes.Status;
import com.prdmanage.module.issue.OaIssueBatch.Item;
import java.time.LocalDate;
import java.util.Objects;

record OaIssueLifecycle(Status status, LocalDate actualCompletionDate, boolean syncOwners, boolean conflict) {
    static final OaIssueLifecycle INITIAL = new OaIssueLifecycle(UNASSIGNED, null, false, false);

    static OaIssueLifecycle evaluate(Item item, Stored before) {
        var archive = item.date("GUIDRQ");
        var engineers = item.engineers();
        if (archive.value() != null) {
            return new OaIssueLifecycle(CLOSED, archive.value(), true, engineers.invalid());
        }
        if (!archive.invalid() && !engineers.names().isEmpty()) {
            return new OaIssueLifecycle(IN_PROGRESS, null, true, engineers.invalid());
        }
        return new OaIssueLifecycle(before == null ? UNASSIGNED : before.status(),
                before == null ? null : before.actualCompletionDate(), false, archive.invalid() || engineers.invalid());
    }

    boolean changed(Stored before) {
        if (before == null) return status != UNASSIGNED || actualCompletionDate != null;
        return status != before.status() || !Objects.equals(actualCompletionDate, before.actualCompletionDate());
    }

    ObjectNode audit(long runId, Stored before) {
        if (!changed(before)) return null;
        return JsonNodeFactory.instance.objectNode()
                .put("runId", Long.toString(runId))
                .put("statusBefore", before == null ? null : before.status().name())
                .put("statusAfter", status.name())
                .put("actualCompletionDateBefore", before == null ? null : dateText(before.actualCompletionDate()))
                .put("actualCompletionDateAfter", dateText(actualCompletionDate));
    }

    private static String dateText(LocalDate date) {
        return date == null ? null : date.toString();
    }
}
