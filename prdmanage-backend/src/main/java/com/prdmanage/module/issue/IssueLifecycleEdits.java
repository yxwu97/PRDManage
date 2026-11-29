package com.prdmanage.module.issue;

import static com.prdmanage.module.issue.IssueTypes.Status.*;

import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.prdmanage.module.issue.IssueMapper.Stored;
import com.prdmanage.module.issue.IssueTypes.Status;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Objects;

record IssueLifecycleEdits(Status status, LocalDate actualCompletionDate, Assignment assignment,
                           Resolution resolution, Closure closure) {
    static IssueLifecycleEdits change(Stored before, Status target, LocalDate actualDate, boolean ownersChanged,
                                      long actor, LocalDate businessDate, LocalDateTime now) {
        var assignment = new Assignment(before.assignedBy(), before.assignedAt());
        var resolution = new Resolution(before.resolvedBy(), before.resolvedOn(), before.resolvedAt());
        var closure = new Closure(before.closedBy(), before.closedOn());
        if (before.status() == target) {
            return new IssueLifecycleEdits(target, actualDate, assignment, resolution, closure);
        }
        if (IssueRules.terminal(before.status()) && !IssueRules.terminal(target)) {
            actualDate = null;
        }
        return switch (target) {
            case UNASSIGNED -> new IssueLifecycleEdits(target, actualDate, Assignment.EMPTY, Resolution.EMPTY, Closure.EMPTY);
            case IN_PROGRESS -> new IssueLifecycleEdits(target, actualDate,
                    before.status() == UNASSIGNED || ownersChanged ? new Assignment(actor, now) : assignment,
                    Resolution.EMPTY, Closure.EMPTY);
            case RESOLVED -> new IssueLifecycleEdits(target, actualDate, assignment,
                    before.status() == CLOSED && !Resolution.EMPTY.equals(resolution)
                            ? resolution : new Resolution(actor, businessDate, now), Closure.EMPTY);
            case CLOSED -> new IssueLifecycleEdits(target, actualDate, assignment, resolution,
                    new Closure(actor, businessDate));
        };
    }

    boolean statusChanged(Stored before) {
        return before.status() != status;
    }

    ObjectNode audit(Stored before) {
        if (!statusChanged(before) && Objects.equals(before.actualCompletionDate(), actualCompletionDate)) {
            return null;
        }
        return JsonNodeFactory.instance.objectNode()
                .put("statusBefore", before.status().name()).put("statusAfter", status.name())
                .put("actualCompletionDateBefore", Objects.toString(before.actualCompletionDate(), null))
                .put("actualCompletionDateAfter", Objects.toString(actualCompletionDate, null));
    }

    record Assignment(Long by, LocalDateTime at) {
        private static final Assignment EMPTY = new Assignment(null, null);
    }

    record Resolution(Long by, LocalDate on, LocalDateTime at) {
        private static final Resolution EMPTY = new Resolution(null, null, null);
    }

    record Closure(Long by, LocalDate on) {
        private static final Closure EMPTY = new Closure(null, null);
    }
}
