package com.prdmanage.module.rd;

import com.prdmanage.common.CurrentUser;
import com.prdmanage.common.PageResult;
import com.prdmanage.common.Result;
import com.prdmanage.module.rd.RdTypes.ActiveTaskSummary;
import com.prdmanage.module.rd.RdTypes.BatchDeleteResult;
import com.prdmanage.module.rd.RdTypes.Role;
import com.prdmanage.module.rd.RdTypes.SortOrderWrite;
import com.prdmanage.module.rd.RdTypes.Task;
import com.prdmanage.module.rd.RdTypes.TaskBatchDelete;
import com.prdmanage.module.rd.RdTypes.TaskDeleteItem;
import com.prdmanage.module.rd.RdTypes.TaskDetail;
import com.prdmanage.module.rd.RdTypes.TaskTransition;
import com.prdmanage.module.rd.RdTypes.TaskWrite;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import java.time.LocalDate;
import java.util.List;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

@Validated
@RestController
@RequestMapping("/api/tasks")
class RdTaskController {
    private final RdTaskService tasks;

    RdTaskController(RdTaskService tasks) {
        this.tasks = tasks;
    }

    @GetMapping
    Result<PageResult<Task>> list(@AuthenticationPrincipal CurrentUser actor,
                                 @RequestParam(required = false) String q,
                                 @RequestParam(required = false) @Positive Long projectId,
                                 @RequestParam(required = false) @Positive Long packageId,
                                 @RequestParam(required = false) @Positive Long ownerId,
                                 @RequestParam(required = false) String status,
                                 @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
                                 LocalDate plannedEndBefore,
                                 @RequestParam(defaultValue = "false") boolean mine,
                                 @RequestParam(defaultValue = "false") boolean overdue,
                                 @RequestParam(defaultValue = "false") boolean superOverdue,
                                 @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
                                 LocalDate completedFrom,
                                 @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
                                 LocalDate completedTo,
                                 @RequestParam(required = false) @Positive Long participantId,
                                 @RequestParam(required = false) Role participantRole,
                                 @RequestParam(defaultValue = "false") boolean unpackaged,
                                 @RequestParam(defaultValue = "false") boolean unassignedOwner,
                                 @RequestParam(defaultValue = "false") boolean visibleProjectOnly,
                                 @RequestParam(defaultValue = "false") boolean activeProjectOnly,
                                 @RequestParam(required = false) String sort,
                                 @RequestParam(defaultValue = "1") int pageNum,
                                 @RequestParam(defaultValue = "10") int pageSize) {
        var filter = new RdTaskFilter(q, projectId, packageId, ownerId, RdTaskFilter.parseStatuses(status),
                plannedEndBefore, mine, false, overdue, superOverdue, completedFrom, completedTo,
                participantId, participantRole, unpackaged, unassignedOwner, visibleProjectOnly, activeProjectOnly);
        return Result.ok(tasks.list(actor, filter, sort, pageNum, pageSize));
    }

    @GetMapping("/summary")
    Result<ActiveTaskSummary> summary(@AuthenticationPrincipal CurrentUser actor) {
        return Result.ok(tasks.activeSummary(actor));
    }

    @GetMapping("/{id}")
    Result<TaskDetail> detail(@AuthenticationPrincipal CurrentUser actor, @PathVariable @Positive long id) {
        return Result.ok(tasks.detail(actor, id));
    }

    @PutMapping("/{id}")
    Result<TaskDetail> update(@AuthenticationPrincipal CurrentUser actor, @PathVariable @Positive long id,
                              @Valid @RequestBody TaskWrite input) {
        return Result.ok(tasks.update(actor, id, input));
    }

    @PostMapping("/{id}/transitions")
    Result<TaskDetail> transition(@AuthenticationPrincipal CurrentUser actor, @PathVariable @Positive long id,
                                  @Valid @RequestBody TaskTransition input) {
        return Result.ok(tasks.transition(actor, id, input));
    }

    @PatchMapping("/{id}/sort-order")
    Result<Task> updateSortOrder(@AuthenticationPrincipal CurrentUser actor, @PathVariable @Positive long id,
                                 @Valid @RequestBody SortOrderWrite input) {
        return Result.ok(tasks.updateSortOrder(actor, id, input));
    }

    @DeleteMapping("/{id}")
    Result<Void> delete(@AuthenticationPrincipal CurrentUser actor, @PathVariable @Positive long id,
                        @RequestParam @PositiveOrZero long version) {
        tasks.delete(actor, List.of(new TaskDeleteItem(id, version)));
        return Result.ok(null);
    }

    @PostMapping("/batch-delete")
    Result<BatchDeleteResult> batchDelete(@AuthenticationPrincipal CurrentUser actor,
                                         @Valid @RequestBody TaskBatchDelete input) {
        return Result.ok(new BatchDeleteResult(tasks.delete(actor, input.items())));
    }
}
