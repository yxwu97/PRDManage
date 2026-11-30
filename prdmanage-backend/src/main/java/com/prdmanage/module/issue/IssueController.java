package com.prdmanage.module.issue;

import static com.prdmanage.module.issue.IssueTypes.*;

import com.prdmanage.common.CurrentUser;
import com.prdmanage.common.PageResult;
import com.prdmanage.common.Result;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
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
    private final IssueHistoricalStatusService historical;

    IssueController(IssueService issues, IssueTransitions transitions, IssueBulkStatusService bulkStatus,
                    IssueHistoricalStatusService historical) {
        this.issues = issues;
        this.transitions = transitions;
        this.bulkStatus = bulkStatus;
        this.historical = historical;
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
                                    @RequestParam(required = false) String proposedFrom,
                                    @RequestParam(required = false) String proposedTo,
                                    @RequestParam(required = false) @Positive Long ownerId,
                                    @RequestParam(defaultValue = "false") boolean unassignedOwner,
                                    @RequestParam(defaultValue = "false") boolean overdue,
                                    @RequestParam(defaultValue = "false") boolean superOverdue,
                                    @RequestParam(required = false) String completedFrom,
                                    @RequestParam(required = false) String completedTo,
                                    @RequestParam(required = false) @Positive Long userId,
                                    @RequestParam(defaultValue = "false") boolean unlinked,
                                    @RequestParam(required = false) String oaPending,
                                    @RequestParam(required = false) String sort,
                                    @RequestParam(defaultValue = "1") int pageNum,
                                    @RequestParam(defaultValue = "10") int pageSize) {
        LocalDate from = IssueFilter.proposedDate(proposedFrom, "proposedFrom");
        LocalDate to = IssueFilter.proposedDate(proposedTo, "proposedTo");
        var filter = new IssueFilter(q, type, status, priorityItemId, moduleItemId, rdProjectId,
                integrationProjectId, productId, deviceModelId, softwareProductId, proposedBy, ownerId,
                unassignedOwner, overdue, userId, unlinked, oaPending, from, to, superOverdue,
                IssueFilter.proposedDate(completedFrom, "completedFrom"),
                IssueFilter.proposedDate(completedTo, "completedTo"));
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

    @GetMapping("/historical-status/candidates")
    Result<HistoricalCandidatePage> historicalCandidates(@AuthenticationPrincipal CurrentUser actor,
                                                         @RequestParam(required = false) String cutoffDate,
                                                         @RequestParam(defaultValue = "1") int pageNum,
                                                         @RequestParam(defaultValue = "10") int pageSize) {
        return Result.ok(historical.candidates(actor, cutoffDate, pageNum, pageSize));
    }

    @PostMapping("/historical-status")
    Result<HistoricalStatusResult> historicalStatus(@AuthenticationPrincipal CurrentUser actor,
                                                    @Valid @RequestBody HistoricalStatusRequest request) {
        return Result.ok(historical.execute(actor, request));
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
