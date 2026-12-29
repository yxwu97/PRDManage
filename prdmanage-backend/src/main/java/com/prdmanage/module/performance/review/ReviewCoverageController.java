package com.prdmanage.module.performance.review;

import com.fasterxml.jackson.databind.JsonNode;
import com.prdmanage.common.CurrentUser;
import com.prdmanage.common.Result;
import java.time.LocalDate;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/oa-sync/review-coverage")
public class ReviewCoverageController {
    private final ReviewCoverageService service;

    public ReviewCoverageController(ReviewCoverageService service) {
        this.service = service;
    }

    public record Check(String requestId, String workflowType, LocalDate cutoffDate, String runId) {}

    @PostMapping
    public Result<JsonNode> check(@AuthenticationPrincipal CurrentUser actor, @RequestBody Check request) {
        var command = new ReviewCoverageService.Command(request.requestId(), request.workflowType(),
                request.cutoffDate(), request.runId());
        return Result.ok(service.check(actor, command));
    }
}
