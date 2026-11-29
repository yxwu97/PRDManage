package com.prdmanage.module.issue;

import static com.prdmanage.module.issue.IssueTypes.Status.*;

import com.prdmanage.common.BusinessClock;
import com.prdmanage.common.CurrentUser;
import com.prdmanage.module.access.TargetType;
import com.prdmanage.module.issue.IssueHtml.Sanitized;
import com.prdmanage.module.issue.IssueTypes.Detail;
import com.prdmanage.module.issue.IssueTypes.Status;
import com.prdmanage.module.issue.IssueTypes.TransitionRequest;
import com.prdmanage.module.system.OperationAudit;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
class IssueTransitions {
    private final IssueService service;
    private final IssueMapper issues;
    private final IssueRelations relations;
    private final IssueHtml html;
    private final IssueContent content;
    private final OperationAudit audit;
    private final BusinessClock clock;
    private final OaIssueSourceMapper oaSources;

    IssueTransitions(IssueService service, IssueMapper issues, IssueRelations relations, IssueHtml html,
                     IssueContent content, OperationAudit audit, BusinessClock clock, OaIssueSourceMapper oaSources) {
        this.service = service;
        this.issues = issues;
        this.relations = relations;
        this.html = html;
        this.content = content;
        this.audit = audit;
        this.clock = clock;
        this.oaSources = oaSources;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Detail change(CurrentUser actor, long issueId, TransitionRequest request) {
        service.requireReadable(actor, issueId);
        var before = service.locked(issueId, request.version());
        var target = next(before.status(), request);
        var now = clock.utcDateTime();
        IssueChecks.boundedText(request.reason(), "reason");
        IssueChecks.boundedText(request.verificationNote(), "verificationNote");
        Sanitized solution = apply(actor, issueId, request);
        issues.move(before, target, request, solution == null ? null : solution.html(),
                actor.id(), clock.businessDate(), now);
        relations.log(before, target, request, actor.id(), now);
        audit.record(actor.id(), TargetType.ISSUE.name(), issueId, request.action().name());
        return service.loadDetail(actor, issueId);
    }

    private Sanitized apply(CurrentUser actor, long issueId, TransitionRequest request) {
        return switch (request.action()) {
            case ASSIGN -> {
                if (request.participants() == null) {
                    throw IssueChecks.field("participants", "请选择责任人和参与人");
                }
                relations.replaceParticipants(issueId, request.participants(), true);
                oaSources.confirmOwners(issueId);
                yield null;
            }
            case RESOLVE -> {
                var solution = html.sanitize(request.solutionHtml(), "solutionHtml");
                content.bindSolution(actor, issueId, solution, request.solutionImageFileIds());
                yield solution;
            }
            case RETURN -> {
                if (request.reason() == null || request.reason().isBlank()) {
                    throw IssueChecks.field("reason", "请填写退回原因");
                }
                yield null;
            }
            case CLOSE -> null;
        };
    }

    private static Status next(Status current, TransitionRequest request) {
        return switch (request.action()) {
            case ASSIGN -> step(current, UNASSIGNED, IN_PROGRESS);
            case RESOLVE -> step(current, IN_PROGRESS, RESOLVED);
            case RETURN -> step(current, RESOLVED, IN_PROGRESS);
            case CLOSE -> step(current, RESOLVED, CLOSED);
        };
    }

    private static Status step(Status current, Status expected, Status target) {
        if (current != expected) {
            throw IssueChecks.invalidTransition("当前状态不支持该工单动作");
        }
        return target;
    }
}
