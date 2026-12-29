package com.prdmanage.module.issue;

import static com.prdmanage.module.issue.IssueTypes.*;

import com.prdmanage.common.CurrentUser;
import com.prdmanage.common.Result;
import com.prdmanage.module.access.OaSourcePolicy;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Positive;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

@Validated
@RestController
@RequestMapping("/api/issues")
class IssueController extends IssueListing {
    private final IssueTransitions transitions;
    private final IssueBulkStatusService bulkStatus;
    private final IssueHistoricalStatusService historical;
    private final IssueHistoricalDateService historicalDates;

    IssueController(IssueService issues, IssueTransitions transitions, IssueBulkStatusService bulkStatus,
                    IssueHistoricalStatusService historical, IssueHistoricalDateService historicalDates) {
        super(issues, false);
        this.transitions = transitions;
        this.bulkStatus = bulkStatus;
        this.historical = historical;
        this.historicalDates = historicalDates;
    }

    @PostMapping
    Result<Detail> create(@AuthenticationPrincipal CurrentUser actor, @Valid @RequestBody Create input,
                          @RequestParam(required = false) String workflowType) {
        if (workflowType != null && !workflowType.isBlank()) throw OaSourcePolicy.readOnly();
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

    @GetMapping("/historical-dates/candidates")
    Result<HistoricalDateCandidatePage> historicalDateCandidates(@AuthenticationPrincipal CurrentUser actor,
            @RequestParam(required = false) String cutoffDate, @RequestParam(defaultValue = "1") int pageNum,
            @RequestParam(defaultValue = "10") int pageSize) {
        return Result.ok(historicalDates.candidates(actor, cutoffDate, pageNum, pageSize));
    }

    @PostMapping("/historical-dates")
    Result<HistoricalStatusResult> historicalDates(@AuthenticationPrincipal CurrentUser actor,
                                                   @Valid @RequestBody HistoricalStatusRequest request) {
        return Result.ok(historicalDates.execute(actor, request));
    }

    @GetMapping("/{id}")
    Result<Detail> detail(@AuthenticationPrincipal CurrentUser actor, @PathVariable @Positive long id) {
        return Result.ok(issues.detail(actor, id));
    }

    @com.prdmanage.module.access.UpdateAction
    @PostMapping("/{id:[0-9]+}")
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
