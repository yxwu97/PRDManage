package com.prdmanage.module.presales;

import static com.prdmanage.module.presales.PresalesTypes.*;
import static com.prdmanage.module.presales.PresalesTypes.Status.*;

import com.prdmanage.common.CurrentUser;
import com.prdmanage.module.issue.IssueChecks;
import com.prdmanage.module.presales.PresalesMapper.Stored;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
class PresalesTransitions {
    private final PresalesService service;
    private final PresalesMapper supports;
    private final PresalesRelations relations;
    private final PresalesContent content;

    PresalesTransitions(PresalesService service, PresalesMapper supports, PresalesRelations relations, PresalesContent content) {
        this.service = service;
        this.supports = supports;
        this.relations = relations;
        this.content = content;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Detail change(CurrentUser actor, long id, TransitionRequest input) {
        service.requireReadable(actor, id);
        var before = service.locked(actor, id, input.version());
        var target = next(before.status(), input.action());
        var moment = service.now();
        var reason = IssueChecks.boundedText(input.reason(), "reason");
        var previousOwners = relations.owners(id);
        var rich = prepare(before, input, reason, moment);
        var edits = PresalesLifecycleEdits.change(before, target, before.actualCompletionDate(), false,
                actor.id(), moment.date(), moment.utc());
        if (rich == null) {
            supports.updateLifecycle(before, edits, moment.utc());
        } else {
            var values = before.values().withRichResults(rich.solutionOr(before.solutionHtml()), rich.reportOr(before.reportHtml()));
            supports.update(before, values, edits, moment.utc());
            content.bind(actor, id, rich);
        }
        service.recordManual(actor, before, edits, TransitionAction.valueOf(input.action().name()), reason, moment.utc(),
                !previousOwners.equals(relations.owners(id)));
        return service.loadDetail(actor, id);
    }

    private PresalesContent.Edits prepare(Stored before, TransitionRequest input, String reason, PresalesService.Moment moment) {
        return switch (input.action()) {
            case ASSIGN -> {
                if (input.participants() == null) throw IssueChecks.field("participants", "请选择责任人和参与人");
                relations.replaceParticipants(before.id(), input.participants(), true, moment.utc());
                yield null;
            }
            case RESOLVE -> content.resolve(input);
            case RETURN -> {
                if (reason == null || reason.isBlank()) throw IssueChecks.field("reason", "请填写退回原因");
                yield null;
            }
            case CLOSE -> null;
        };
    }

    private static Status next(Status current, Action action) {
        return switch (action) {
            case ASSIGN -> step(current, UNASSIGNED, IN_PROGRESS);
            case RESOLVE -> step(current, IN_PROGRESS, RESOLVED);
            case RETURN -> step(current, RESOLVED, IN_PROGRESS);
            case CLOSE -> step(current, RESOLVED, CLOSED);
        };
    }

    private static Status step(Status current, Status expected, Status target) {
        if (current != expected) throw PresalesRules.invalidTransition();
        return target;
    }
}
