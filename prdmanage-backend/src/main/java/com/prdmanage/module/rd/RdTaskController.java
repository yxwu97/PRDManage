package com.prdmanage.module.rd;

import com.prdmanage.common.CurrentUser;
import com.prdmanage.common.PageResult;
import com.prdmanage.common.Result;
import com.prdmanage.module.rd.RdTypes.Task;
import com.prdmanage.module.rd.RdTypes.TaskDetail;
import com.prdmanage.module.rd.RdTypes.TaskStatus;
import com.prdmanage.module.rd.RdTypes.TaskTransition;
import com.prdmanage.module.rd.RdTypes.TaskWrite;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Positive;
import java.time.LocalDate;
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
                                 @RequestParam(required = false) TaskStatus status,
                                 @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
                                 LocalDate plannedEndBefore,
                                 @RequestParam(defaultValue = "true") boolean mine,
                                 @RequestParam(defaultValue = "false") boolean overdue,
                                 @RequestParam(defaultValue = "false") boolean superOverdue,
                                 @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
                                 LocalDate completedFrom,
                                 @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
                                 LocalDate completedTo,
                                 @RequestParam(required = false) String sort,
                                 @RequestParam(defaultValue = "1") int pageNum,
                                 @RequestParam(defaultValue = "10") int pageSize) {
        var filter = new RdTaskFilter(q, projectId, packageId, ownerId, status, plannedEndBefore, mine, false,
                overdue, superOverdue, completedFrom, completedTo);
        return Result.ok(tasks.list(actor, filter, sort, pageNum, pageSize));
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
}
