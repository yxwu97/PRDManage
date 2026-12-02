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
        return change(before, target, actualDate, ownersChanged, actor, businessDate, now,
                editClosure(before, target, false, null, actor, businessDate));
    }

    static IssueLifecycleEdits change(Stored before, Status target, LocalDate actualDate, boolean ownersChanged,
                                      long actor, LocalDate businessDate, LocalDateTime now, Closure closure) {
        var assignment = new Assignment(before.assignedBy(), before.assignedAt());
        var resolution = new Resolution(before.resolvedBy(), before.resolvedOn(), before.resolvedAt());
        if (before.status() == target) {
            return new IssueLifecycleEdits(target, actualDate, assignment, resolution, closure);
        }
        if (IssueRules.terminal(before.status()) && !IssueRules.terminal(target)) {
            actualDate = null;
        }
        return switch (target) {
            case UNASSIGNED -> new IssueLifecycleEdits(target, actualDate, Assignment.EMPTY, Resolution.EMPTY, closure);
            case IN_PROGRESS -> new IssueLifecycleEdits(target, actualDate,
                    before.status() == UNASSIGNED || ownersChanged ? new Assignment(actor, now) : assignment,
                    Resolution.EMPTY, closure);
            case RESOLVED -> new IssueLifecycleEdits(target, actualDate, assignment,
                    before.status() == CLOSED && !Resolution.EMPTY.equals(resolution)
                            ? resolution : new Resolution(actor, businessDate, now), closure);
            case CLOSED -> new IssueLifecycleEdits(target, actualDate, assignment, resolution, closure);
        };
    }

    static Closure editClosure(Stored before, Status target, boolean explicitDate, LocalDate date, long actor,
                               LocalDate businessDate) {
        if (target != CLOSED) return Closure.EMPTY;
        if (explicitDate) {
            return new Closure(Objects.requireNonNullElse(before.closedBy(), actor), date);
        }
        return before.status() == CLOSED
                ? new Closure(before.closedBy(), before.closedOn()) : new Closure(actor, businessDate);
    }

    boolean statusChanged(Stored before) {
        return before.status() != status;
    }

    ObjectNode audit(Stored before) {
        boolean closureDateChanged = !Objects.equals(before.closedOn(), closure.on());
        if (!statusChanged(before) && Objects.equals(before.actualCompletionDate(), actualCompletionDate)
                && !closureDateChanged) {
            return null;
        }
        var changes = JsonNodeFactory.instance.objectNode()
                .put("statusBefore", before.status().name()).put("statusAfter", status.name())
                .put("actualCompletionDateBefore", Objects.toString(before.actualCompletionDate(), null))
                .put("actualCompletionDateAfter", Objects.toString(actualCompletionDate, null));
        if (closureDateChanged) {
            changes.put("closedOnBefore", Objects.toString(before.closedOn(), null))
                    .put("closedOnAfter", Objects.toString(closure.on(), null));
        }
        return changes;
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
