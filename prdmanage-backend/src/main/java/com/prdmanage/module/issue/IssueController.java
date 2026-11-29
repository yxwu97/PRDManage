package com.prdmanage.module.issue;

import static com.prdmanage.module.issue.IssueTypes.*;

import com.prdmanage.common.CurrentUser;
import com.prdmanage.common.PageResult;
import com.prdmanage.common.Result;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.util.List;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

@Validated
@RestController
@RequestMapping("/api/issues")
class IssueController {
    private final IssueService issues;
    private final IssueTransitions transitions;
    private final IssueBulkStatusService bulkStatus;

    IssueController(IssueService issues, IssueTransitions transitions, IssueBulkStatusService bulkStatus) {
        this.issues = issues;
        this.transitions = transitions;
        this.bulkStatus = bulkStatus;
    }

    @GetMapping
    Result<PageResult<Summary>> list(@AuthenticationPrincipal CurrentUser actor,
                                    @RequestParam(required = false) @Size(max = 200) String q,
                                    @RequestParam(required = false) Type type,
                                    @RequestParam(required = false) List<Status> status,
                                    @RequestParam(required = false) @Positive Long priorityItemId,
                                    @RequestParam(required = false) String moduleItemId,
                                    @RequestParam(required = false) @Positive Long rdProjectId,
                                    @RequestParam(required = false) @Positive Long integrationProjectId,
                                    @RequestParam(required = false) @Positive Long productId,
                                    @RequestParam(required = false) @Positive Long deviceModelId,
                                    @RequestParam(required = false) @Positive Long softwareProductId,
                                    @RequestParam(required = false) @Positive Long proposedBy,
                                    @RequestParam(required = false) @Positive Long ownerId,
                                    @RequestParam(required = false) @Positive Long userId,
                                    @RequestParam(defaultValue = "false") boolean unlinked,
                                    @RequestParam(required = false) String oaPending,
                                    @RequestParam(required = false) String sort,
                                    @RequestParam(defaultValue = "1") int pageNum,
                                    @RequestParam(defaultValue = "10") int pageSize) {
        var filter = new IssueFilter(q, type, status, priorityItemId, moduleItemId, rdProjectId,
                integrationProjectId, productId, deviceModelId, softwareProductId, proposedBy, ownerId, userId, unlinked, oaPending);
        return Result.ok(issues.list(actor, filter, sort, pageNum, pageSize));
    }

    @PostMapping
    Result<Detail> create(@AuthenticationPrincipal CurrentUser actor, @Valid @RequestBody Create input) {
        return Result.ok(issues.create(actor, input));
    }

    @PostMapping("/batch-status")
    Result<BatchStatusResult> batchStatus(@AuthenticationPrincipal CurrentUser actor,
                                         @Valid @RequestBody BatchStatusRequest input) {
        return Result.ok(bulkStatus.change(actor, input));
    }

    @GetMapping("/{id}")
    Result<Detail> detail(@AuthenticationPrincipal CurrentUser actor, @PathVariable @Positive long id) {
        return Result.ok(issues.detail(actor, id));
    }

    @PutMapping("/{id}")
    Result<Detail> update(@AuthenticationPrincipal CurrentUser actor, @PathVariable @Positive long id,
                          @Valid @RequestBody Update input) {
        return Result.ok(issues.update(actor, id, input));
    }

    @PatchMapping("/{id}/priority")
    Result<Summary> updatePriority(@AuthenticationPrincipal CurrentUser actor, @PathVariable @Positive long id,
                                   @Valid @RequestBody PriorityUpdate input) {
        return Result.ok(issues.updatePriority(actor, id, input));
    }

    @PostMapping("/{id}/transitions")
    Result<Detail> transition(@AuthenticationPrincipal CurrentUser actor, @PathVariable @Positive long id,
                              @Valid @RequestBody TransitionRequest input) {
        return Result.ok(transitions.change(actor, id, input));
    }
}
