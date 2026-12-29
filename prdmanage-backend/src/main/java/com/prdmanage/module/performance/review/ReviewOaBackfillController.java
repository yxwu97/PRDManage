package com.prdmanage.module.performance.review;

import com.fasterxml.jackson.databind.JsonNode;
import com.prdmanage.common.CurrentUser;
import com.prdmanage.common.Result;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/oa-sync/review-backfill")
public class ReviewOaBackfillController {
    private final ReviewOaBackfillService service;

    public ReviewOaBackfillController(ReviewOaBackfillService service) {
        this.service = service;
    }

    @PostMapping
    public Result<JsonNode> backfill(@AuthenticationPrincipal CurrentUser actor,
                                     @RequestBody ReviewOaBackfillService.Request request) {
        return Result.ok(service.restore(actor,request));
    }
}
