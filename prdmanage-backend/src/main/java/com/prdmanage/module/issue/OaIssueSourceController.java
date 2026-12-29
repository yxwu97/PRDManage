package com.prdmanage.module.issue;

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
class OaIssueSourceController {
    record Review(@NotNull @Pattern(regexp = "[0-9a-f]{64}") String contentHash) {}
    record Customer(@NotNull @PositiveOrZero Long version, @NotNull @Size(max = 1536) String customerName) {}

    private final OaIssueSourceService sources;
    OaIssueSourceController(OaIssueSourceService sources) { this.sources = sources; }

    @GetMapping("/api/issues/{id}/oa-source")
    Result<OaIssueSourceMapper.View> get(@AuthenticationPrincipal CurrentUser actor, @PathVariable @Positive long id) {
        return Result.ok(sources.get(actor, id));
    }

    @PostMapping("/api/issues/{id}/oa-source/acknowledge")
    Result<OaIssueSourceMapper.View> acknowledge(@AuthenticationPrincipal CurrentUser actor, @PathVariable @Positive long id,
                                                 @Valid @RequestBody Review review) {
        return Result.ok(sources.acknowledge(actor, id, review.contentHash()));
    }

    @com.prdmanage.module.access.UpdateAction
    @PostMapping("/api/oa-sync/issues/{id}/customer")
    Result<OaIssueSourceMapper.View> customer(@AuthenticationPrincipal CurrentUser actor, @PathVariable @Positive long id,
                                               @Valid @RequestBody Customer input) {
        return Result.ok(sources.customer(actor, id, input.version(), input.customerName()));
    }
}
