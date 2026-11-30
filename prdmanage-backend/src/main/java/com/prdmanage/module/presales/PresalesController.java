package com.prdmanage.module.presales;

import static com.prdmanage.module.presales.PresalesTypes.*;

import com.fasterxml.jackson.databind.node.TextNode;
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
@RequestMapping("/api/presales-supports")
class PresalesController {
    private final PresalesService service;
    private final PresalesTransitions transitions;
    private final PresalesBulkStatusService bulkStatus;
    private final PresalesHistoricalStatusService historicalStatus;

    PresalesController(PresalesService service, PresalesTransitions transitions, PresalesBulkStatusService bulkStatus,
                       PresalesHistoricalStatusService historicalStatus) {
        this.service = service;
        this.transitions = transitions;
        this.bulkStatus = bulkStatus;
        this.historicalStatus = historicalStatus;
    }

    @GetMapping
    Result<PageResult<Summary>> list(@AuthenticationPrincipal CurrentUser actor,
                                     @RequestParam(required = false) @Size(max = 200) String q,
                                     @RequestParam(required = false) List<Status> status,
                                     @RequestParam(required = false) String oaPending,
                                     @RequestParam(required = false) @Positive Long importanceItemId,
                                     @RequestParam(required = false) @Positive Long urgencyItemId,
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
                                     @RequestParam(defaultValue = "false") boolean unlinked,
                                     @RequestParam(required = false) String sort,
                                     @RequestParam(defaultValue = "1") int pageNum,
                                     @RequestParam(defaultValue = "10") int pageSize) {
        var from = PresalesRules.date(TextNode.valueOf(proposedFrom), null, "proposedFrom");
        var to = PresalesRules.date(TextNode.valueOf(proposedTo), null, "proposedTo");
        var filter = new PresalesFilter(q, status, oaPending, importanceItemId, urgencyItemId,
                rdProjectId, integrationProjectId, productId, deviceModelId, softwareProductId, proposedBy,
                from, to, ownerId, unassignedOwner, overdue, unlinked, superOverdue,
                PresalesRules.date(TextNode.valueOf(completedFrom), null, "completedFrom"),
                PresalesRules.date(TextNode.valueOf(completedTo), null, "completedTo"));
        return Result.ok(service.list(actor, filter, sort, pageNum, pageSize));
    }

    @PostMapping
    Result<Detail> create(@AuthenticationPrincipal CurrentUser actor, @Valid @RequestBody Create input) {
        return Result.ok(service.create(actor, input));
    }

    @GetMapping("/{id}")
    Result<Detail> detail(@AuthenticationPrincipal CurrentUser actor, @PathVariable @Positive long id) {
        return Result.ok(service.detail(actor, id));
    }

    @PutMapping("/{id}")
    Result<Detail> update(@AuthenticationPrincipal CurrentUser actor, @PathVariable @Positive long id,
                          @Valid @RequestBody Update input) {
        return Result.ok(service.update(actor, id, input));
    }

    @PostMapping("/{id}/transitions")
    Result<Detail> transition(@AuthenticationPrincipal CurrentUser actor, @PathVariable @Positive long id,
                              @Valid @RequestBody TransitionRequest input) {
        return Result.ok(transitions.change(actor, id, input));
    }

    @PostMapping("/batch-status")
    Result<BatchStatusResult> batchStatus(@AuthenticationPrincipal CurrentUser actor, @Valid @RequestBody BatchStatusRequest input) {
        return Result.ok(bulkStatus.change(actor, input));
    }

    @GetMapping("/historical-status/candidates")
    Result<HistoricalCandidatePage> historicalCandidates(@AuthenticationPrincipal CurrentUser actor,
                                                       @RequestParam(required = false) String cutoffDate,
                                                       @RequestParam(defaultValue = "1") int pageNum,
                                                       @RequestParam(defaultValue = "10") int pageSize) {
        return Result.ok(historicalStatus.candidates(actor, cutoffDate, pageNum, pageSize));
    }

    @PostMapping("/historical-status")
    Result<HistoricalStatusResult> historicalStatus(@AuthenticationPrincipal CurrentUser actor,
                                                   @Valid @RequestBody HistoricalStatusRequest input) {
        return Result.ok(historicalStatus.execute(actor, input));
    }
}
