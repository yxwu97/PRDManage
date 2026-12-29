package com.prdmanage.module.integration;

import static com.prdmanage.module.integration.IntegrationTypes.*;
import static com.prdmanage.module.integration.IntegrationMergeTypes.*;

import com.prdmanage.common.CurrentUser;
import com.prdmanage.module.sequence.NumberSequenceService;
import com.prdmanage.module.sequence.SequenceKey;
import com.prdmanage.common.PageResult;
import com.prdmanage.common.Result;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import java.util.List;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.util.MultiValueMap;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

@Validated
@RestController
@RequestMapping("/api/integration-projects")
class IntegrationProjectController {
    private final IntegrationProjectService projects;
    private final IntegrationProjectMergeService merges;

    private final NumberSequenceService numbers;

    IntegrationProjectController(IntegrationProjectService projects, IntegrationProjectMergeService merges,
                                 NumberSequenceService numbers) {
        this.numbers = numbers;
        this.projects = projects;
        this.merges = merges;
    }

    @GetMapping
    Result<PageResult<Project>> list(@AuthenticationPrincipal CurrentUser actor, @ModelAttribute ProjectFilter filter,
                                    @RequestParam(required=false) String sort,
                                    @RequestParam(defaultValue="1") int pageNum,
                                    @RequestParam(defaultValue="10") int pageSize) {
        return Result.ok(projects.list(actor, filter, sort, pageNum, pageSize));
    }

    @GetMapping("/merge-preview")
    Result<List<MergeCandidate>> mergePreview(@AuthenticationPrincipal CurrentUser actor,
                                             @RequestParam MultiValueMap<String, String> parameters) {
        return Result.ok(merges.preview(actor, parameters.get("ids")));
    }

    @PostMapping("/merge")
    Result<ProjectMergeResult> merge(@AuthenticationPrincipal CurrentUser actor,
                                      @Valid @RequestBody ProjectMergeRequest data) {
        return Result.ok(merges.merge(actor, data));
    }

    @GetMapping("/{id}")
    Result<Project> detail(@AuthenticationPrincipal CurrentUser actor, @PathVariable @Positive long id) {
        return Result.ok(projects.detail(actor, id));
    }

    @PostMapping
    Result<Project> create(@AuthenticationPrincipal CurrentUser actor, @Valid @RequestBody ProjectWrite data) {
        return Result.ok(projects.create(actor, data, numbers.next(SequenceKey.OA_PROJECT)));
    }

    @com.prdmanage.module.access.UpdateAction
    @PostMapping("/{id:[0-9]+}")
    Result<Project> update(@AuthenticationPrincipal CurrentUser actor, @PathVariable @Positive long id,
                           @Valid @RequestBody ProjectWrite data) {
        return Result.ok(projects.update(actor, id, data));
    }

    @PostMapping("/{id}/transitions")
    Result<Project> transition(@AuthenticationPrincipal CurrentUser actor, @PathVariable @Positive long id,
                               @Valid @RequestBody ProjectTransition data) {
        return Result.ok(projects.transition(actor, id, data));
    }

    @PostMapping("/{id}/acceptance")
    Result<AcceptanceResult> acceptance(@AuthenticationPrincipal CurrentUser actor, @PathVariable @Positive long id,
                                        @Valid @RequestBody Acceptance data) {
        return Result.ok(projects.accept(actor, id, data));
    }

    @GetMapping("/{id}/issues")
    Result<PageResult<IssueLink>> issues(@AuthenticationPrincipal CurrentUser actor, @PathVariable @Positive long id,
                                       @RequestParam(defaultValue="1") int pageNum,
                                       @RequestParam(defaultValue="10") int pageSize) {
        return Result.ok(projects.issues(actor, id, pageNum, pageSize));
    }

    @DeleteMapping("/{id}")
    Result<Void> delete(@AuthenticationPrincipal CurrentUser actor, @PathVariable @Positive long id,
                        @RequestParam @PositiveOrZero long version) {
        projects.delete(actor, id, version);
        return Result.ok(null);
    }
}
