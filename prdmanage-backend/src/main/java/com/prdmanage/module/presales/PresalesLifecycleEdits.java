package com.prdmanage.module.presales;

import static com.prdmanage.module.presales.PresalesTypes.Status.*;

import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.prdmanage.module.presales.PresalesMapper.Stored;
import com.prdmanage.module.presales.PresalesTypes.Status;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Objects;

record PresalesLifecycleEdits(Status status, LocalDate actualCompletionDate, Assignment assignment,
                              Resolution resolution, Closure closure) {
    static final PresalesLifecycleEdits INITIAL = new PresalesLifecycleEdits(UNASSIGNED, null,
            Assignment.EMPTY, Resolution.EMPTY, Closure.EMPTY);

    static PresalesLifecycleEdits change(Stored before, Status target, LocalDate actualDate, boolean ownersChanged,
                                         long actor, LocalDate businessDate, LocalDateTime now) {
        var assignment = new Assignment(before.assignedBy(), before.assignedOn(), before.assignedAt());
        var resolution = new Resolution(before.resolvedBy(), before.resolvedOn(), before.resolvedAt());
        var closure = new Closure(before.closedBy(), before.closedOn());
        if (before.status() == target) {
            if (target == IN_PROGRESS && ownersChanged) assignment = new Assignment(actor, businessDate, now);
            return new PresalesLifecycleEdits(target, actualDate, assignment, resolution, closure);
        }
        if (terminal(before.status()) && !terminal(target)) actualDate = null;
        return switch (target) {
            case UNASSIGNED -> new PresalesLifecycleEdits(target, actualDate,
                    Assignment.EMPTY, Resolution.EMPTY, Closure.EMPTY);
            case IN_PROGRESS -> new PresalesLifecycleEdits(target, actualDate,
                    before.status() == UNASSIGNED || ownersChanged ? new Assignment(actor, businessDate, now) : assignment,
                    Resolution.EMPTY, Closure.EMPTY);
            case RESOLVED -> new PresalesLifecycleEdits(target, actualDate, assignment,
                    before.status() == CLOSED && !Resolution.EMPTY.equals(resolution)
                            ? resolution : new Resolution(actor, businessDate, now), Closure.EMPTY);
            case CLOSED -> new PresalesLifecycleEdits(target, actualDate, assignment, resolution,
                    new Closure(actor, businessDate));
        };
    }

    static PresalesLifecycleEdits fromOa(Stored before, Status target, LocalDate actualDate) {
        if (before == null) return new PresalesLifecycleEdits(target, actualDate,
                Assignment.EMPTY, Resolution.EMPTY, Closure.EMPTY);
        var assignment = new Assignment(before.assignedBy(), before.assignedOn(), before.assignedAt());
        var resolution = new Resolution(before.resolvedBy(), before.resolvedOn(), before.resolvedAt());
        var closure = new Closure(before.closedBy(), before.closedOn());
        return new PresalesLifecycleEdits(target, actualDate, target == UNASSIGNED ? Assignment.EMPTY : assignment,
                terminal(target) ? resolution : Resolution.EMPTY, target == CLOSED ? closure : Closure.EMPTY);
    }

    static boolean terminal(Status status) {
        return status == RESOLVED || status == CLOSED;
    }

    ObjectNode audit(Stored before) {
        if (before.status() == status && Objects.equals(before.actualCompletionDate(), actualCompletionDate)) return null;
        return JsonNodeFactory.instance.objectNode()
                .put("statusBefore", before.status().name()).put("statusAfter", status.name())
                .put("actualCompletionDateBefore", Objects.toString(before.actualCompletionDate(), null))
                .put("actualCompletionDateAfter", Objects.toString(actualCompletionDate, null));
    }

    record Assignment(Long by, LocalDate on, LocalDateTime at) {
        private static final Assignment EMPTY = new Assignment(null, null, null);
    }

    record Resolution(Long by, LocalDate on, LocalDateTime at) {
        private static final Resolution EMPTY = new Resolution(null, null, null);
    }

    record Closure(Long by, LocalDate on) {
        private static final Closure EMPTY = new Closure(null, null);
    }
}
