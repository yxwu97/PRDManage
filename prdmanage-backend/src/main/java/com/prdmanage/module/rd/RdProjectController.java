package com.prdmanage.module.rd;

import com.prdmanage.common.CurrentUser;
import com.prdmanage.common.PageResult;
import com.prdmanage.common.Result;
import com.prdmanage.module.rd.RdTypes.Archive;
import com.prdmanage.module.rd.RdTypes.Project;
import com.prdmanage.module.rd.RdTypes.ProjectMove;
import com.prdmanage.module.rd.RdTypes.ProjectStatus;
import com.prdmanage.module.rd.RdTypes.ProjectTransition;
import com.prdmanage.module.rd.RdTypes.ProjectType;
import com.prdmanage.module.rd.RdTypes.ProjectWrite;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

@Validated
@RestController
@RequestMapping("/api/rd-projects")
class RdProjectController {
    private final RdProjectService projects;

    RdProjectController(RdProjectService projects) {
        this.projects = projects;
    }

    @GetMapping
    Result<PageResult<Project>> list(@AuthenticationPrincipal CurrentUser actor,
                                    @RequestParam(required = false) String q,
                                    @RequestParam(required = false) ProjectType projectType,
                                    @RequestParam(required = false) ProjectStatus status,
                                    @RequestParam(required = false) Archive archive,
                                    @RequestParam(required = false) @Positive Long parentId,
                                    @RequestParam(defaultValue = "false") boolean tree,
                                    @RequestParam(required = false) String sort,
                                    @RequestParam(defaultValue = "1") int pageNum,
                                    @RequestParam(defaultValue = "10") int pageSize) {
        var filter = new RdProjectFilter(q, projectType, status, archive, parentId, tree);
        return Result.ok(projects.list(actor, filter, sort, pageNum, pageSize));
    }

    @GetMapping("/{id}")
    Result<Project> detail(@AuthenticationPrincipal CurrentUser actor, @PathVariable @Positive long id) {
        return Result.ok(projects.detail(actor, id));
    }

    @PostMapping
    Result<Project> create(@AuthenticationPrincipal CurrentUser actor, @Valid @RequestBody ProjectWrite input) {
        return Result.ok(projects.create(actor, input));
    }

    @com.prdmanage.module.access.UpdateAction
    @PostMapping("/{id:[0-9]+}")
    Result<Project> update(@AuthenticationPrincipal CurrentUser actor, @PathVariable @Positive long id,
                           @Valid @RequestBody ProjectWrite input) {
        return Result.ok(projects.update(actor, id, input));
    }

    @com.prdmanage.module.access.UpdateAction
    @PostMapping("/{id}/parent")
    Result<Project> move(@AuthenticationPrincipal CurrentUser actor, @PathVariable @Positive long id,
                         @Valid @RequestBody ProjectMove input) {
        return Result.ok(projects.move(actor, id, input));
    }

    @PostMapping("/{id}/transitions")
    Result<Project> transition(@AuthenticationPrincipal CurrentUser actor, @PathVariable @Positive long id,
                               @Valid @RequestBody ProjectTransition input) {
        return Result.ok(projects.transition(actor, id, input));
    }

    @DeleteMapping("/{id}")
    Result<Void> delete(@AuthenticationPrincipal CurrentUser actor, @PathVariable @Positive long id,
                        @RequestParam @PositiveOrZero long version) {
        projects.delete(actor, id, version);
        return Result.ok(null);
    }
}
