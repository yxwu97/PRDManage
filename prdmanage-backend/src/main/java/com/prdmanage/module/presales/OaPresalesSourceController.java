package com.prdmanage.module.presales;

import com.prdmanage.common.CurrentUser;
import com.prdmanage.common.Result;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

@RestController
@Validated
class OaPresalesSourceController {
    record Review(@NotNull @Pattern(regexp = "[0-9a-f]{64}") String contentHash) {}
    record Customer(@NotNull @PositiveOrZero Long version, @NotNull @Size(max = 1536) String customerName) {}

    private final OaPresalesSourceService sources;
    private final PresalesMapper supports;

    OaPresalesSourceController(OaPresalesSourceService sources, PresalesMapper supports) {
        this.sources = sources;
        this.supports = supports;
    }

    @GetMapping("/api/presales-supports/{id}/oa-source")
    Result<OaPresalesSourceMapper.View> get(@RequestParam(required = false) String workflowType,
                                               @AuthenticationPrincipal CurrentUser actor, @PathVariable @Positive long id) {
        supports.requireWorkflow(id, PresalesTypes.Workflow.parse(workflowType));
        return Result.ok(sources.get(actor, id));
    }

    @PostMapping("/api/presales-supports/{id}/oa-source/acknowledge")
    Result<OaPresalesSourceMapper.View> acknowledge(@RequestParam(required = false) String workflowType,
                                               @AuthenticationPrincipal CurrentUser actor, @PathVariable @Positive long id,
                                                 @Valid @RequestBody Review review) {
        supports.requireWorkflow(id, PresalesTypes.Workflow.parse(workflowType));
        return Result.ok(sources.rejectWrite(actor, id));
    }

    @com.prdmanage.module.access.UpdateAction
    @PostMapping("/api/oa-sync/presales/{id}/customer")
    Result<OaPresalesSourceMapper.View> customer(@RequestParam(required = false) String workflowType,
                                               @AuthenticationPrincipal CurrentUser actor, @PathVariable @Positive long id,
                                               @Valid @RequestBody Customer input) {
        supports.requireWorkflow(id, PresalesTypes.Workflow.parse(workflowType));
        return Result.ok(sources.rejectWrite(actor, id));
    }
}
