package com.prdmanage.module.integration;

import static com.prdmanage.module.integration.IntegrationTypes.*;

import com.prdmanage.common.CurrentUser;
import com.prdmanage.common.PageResult;
import com.prdmanage.common.Result;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Positive;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

@Validated
@RestController
@RequestMapping("/api")
class IntegrationTaskController {
    private final IntegrationTaskService tasks;

    IntegrationTaskController(IntegrationTaskService tasks) {
        this.tasks = tasks;
    }

    @GetMapping("/integration-tasks")
    Result<PageResult<Task>> list(@AuthenticationPrincipal CurrentUser actor, @Valid @ModelAttribute TaskFilter filter,
                                 @RequestParam(required=false) String sort, @RequestParam(defaultValue="1") int pageNum,
                                 @RequestParam(defaultValue="10") int pageSize) {
        return Result.ok(tasks.list(actor, filter, sort, pageNum, pageSize, true));
    }

    @GetMapping("/integration-projects/{projectId}/tasks")
    Result<PageResult<Task>> projectTasks(@AuthenticationPrincipal CurrentUser actor, @PathVariable @Positive long projectId,
                                         @Valid @ModelAttribute TaskFilter filter, @RequestParam(required=false) String sort,
                                         @RequestParam(defaultValue="1") int pageNum, @RequestParam(defaultValue="10") int pageSize) {
        var scoped = new TaskFilter(projectId, filter.ownerId(), filter.status(), filter.plannedEndBefore(), filter.q());
        return Result.ok(tasks.list(actor, scoped, sort, pageNum, pageSize, false));
    }

    @PostMapping("/integration-projects/{projectId}/tasks")
    Result<TaskDetail> create(@AuthenticationPrincipal CurrentUser actor, @PathVariable @Positive long projectId,
                              @Valid @RequestBody TaskWrite data) {
        return Result.ok(tasks.create(actor, projectId, data));
    }

    @com.prdmanage.module.access.UpdateAction
    @PostMapping("/integration-projects/{projectId}/tasks/{taskId}")
    Result<TaskDetail> update(@AuthenticationPrincipal CurrentUser actor, @PathVariable @Positive long projectId,
                              @PathVariable @Positive long taskId, @Valid @RequestBody TaskWrite data) {
        return Result.ok(tasks.update(actor, projectId, taskId, data));
    }

    @GetMapping("/integration-tasks/{id}")
    Result<TaskDetail> detail(@AuthenticationPrincipal CurrentUser actor, @PathVariable @Positive long id) {
        return Result.ok(tasks.detail(actor, id));
    }

    @PostMapping("/integration-tasks/{id}/transitions")
    Result<TaskDetail> transition(@AuthenticationPrincipal CurrentUser actor, @PathVariable @Positive long id,
                                 @Valid @RequestBody TaskTransition data) {
        return Result.ok(tasks.transition(actor, id, data));
    }
}
