package com.prdmanage.module.issue;

import static com.prdmanage.module.issue.IssueTypes.*;

import com.prdmanage.common.CurrentUser;
import com.prdmanage.common.Result;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Positive;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

@Validated
@RestController
@RequestMapping("/api/technical-support/operations")
class OperationsSupportController extends IssueListing {
    private final IssueTransitions transitions;
    private final IssueBulkStatusService bulkStatus;
    private final OaIssueSourceService sources;

    OperationsSupportController(IssueService issues, IssueTransitions transitions,
                                IssueBulkStatusService bulkStatus, OaIssueSourceService sources) {
        super(issues, true);
        this.transitions = transitions;
        this.bulkStatus = bulkStatus;
        this.sources = sources;
    }

    @GetMapping("/{id}")
    Result<Detail> detail(@AuthenticationPrincipal CurrentUser actor, @PathVariable @Positive long id) {
        issues.requireOperationsSource(actor, id);
        return Result.ok(issues.detail(actor, id));
    }

    @com.prdmanage.module.access.UpdateAction
    @PostMapping("/{id}")
    Result<Detail> update(@AuthenticationPrincipal CurrentUser actor, @PathVariable @Positive long id,
                          @Valid @RequestBody Update input) {
        issues.requireOperationsSource(actor, id);
        return Result.ok(issues.update(actor, id, input));
    }

    @PatchMapping("/{id}/priority")
    Result<Summary> priority(@AuthenticationPrincipal CurrentUser actor, @PathVariable @Positive long id,
                             @Valid @RequestBody PriorityUpdate input) {
        issues.requireOperationsSource(actor, id);
        return Result.ok(issues.updatePriority(actor, id, input));
    }

    @PostMapping("/{id}/transitions")
    Result<Detail> transition(@AuthenticationPrincipal CurrentUser actor, @PathVariable @Positive long id,
                              @Valid @RequestBody TransitionRequest input) {
        issues.requireOperationsSource(actor, id);
        return Result.ok(transitions.change(actor, id, input));
    }

    @GetMapping("/{id}/oa-source")
    Result<OaIssueSourceMapper.View> source(@AuthenticationPrincipal CurrentUser actor, @PathVariable @Positive long id) {
        issues.requireOperationsSource(actor, id);
        return Result.ok(sources.get(actor, id));
    }

    @PostMapping("/{id}/oa-source/acknowledge")
    Result<OaIssueSourceMapper.View> acknowledge(@AuthenticationPrincipal CurrentUser actor,
                                                 @PathVariable @Positive long id,
                                                 @Valid @RequestBody OaIssueSourceController.Review input) {
        issues.requireOperationsSource(actor, id);
        return Result.ok(sources.acknowledge(actor, id, input.contentHash()));
    }

    @PostMapping("/batch-status")
    Result<BatchStatusResult> batch(@AuthenticationPrincipal CurrentUser actor,
                                    @Valid @RequestBody BatchStatusRequest input) {
        return Result.ok(bulkStatus.changeOperations(actor, input));
    }
}
