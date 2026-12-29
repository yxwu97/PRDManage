package com.prdmanage.module.performance.review;

import static com.prdmanage.module.performance.review.ReviewAdjustmentTypes.*;

import com.fasterxml.jackson.databind.JsonNode;
import com.prdmanage.common.CurrentUser;
import com.prdmanage.common.PageResult;
import com.prdmanage.common.Result;
import java.util.Map;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/performance/reviews/{month}/adjustments")
public class ReviewAdjustmentController {
    private final ReviewAdjustmentQueryService queries;
    private final ReviewTypes dates;
    private final ReviewAdjustmentService changes;

    public ReviewAdjustmentController(ReviewAdjustmentQueryService queries,ReviewTypes dates,ReviewAdjustmentService changes) {
        this.queries=queries;
        this.dates=dates;
        this.changes=changes;
    }

    @GetMapping
    Result<Listing> list(@AuthenticationPrincipal CurrentUser actor,@PathVariable String month,
                         @ModelAttribute Query query) {
        return Result.ok(queries.list(actor,dates.month(month),query));
    }

    @GetMapping("/people")
    Result<PageResult<Map<String,Object>>> people(@AuthenticationPrincipal CurrentUser actor,@PathVariable String month,
                                                  @ModelAttribute Query query) {
        return Result.ok(queries.people(actor,dates.month(month),query));
    }

    @GetMapping("/editor-context")
    Result<Map<String,Object>> editorContext(@AuthenticationPrincipal CurrentUser actor,@PathVariable String month,
                                             @ModelAttribute Query query) {
        return Result.ok(queries.editorContext(actor,dates.month(month),query));
    }

    @GetMapping("/detail")
    Result<Map<String,Object>> detail(@AuthenticationPrincipal CurrentUser actor,@PathVariable String month,
                                      @ModelAttribute Query query,@ModelAttribute Location location) {
        return Result.ok(queries.detail(actor,dates.month(month),query,location));
    }

    @GetMapping("/history")
    Result<PageResult<Map<String,Object>>> history(@AuthenticationPrincipal CurrentUser actor,@PathVariable String month,
                                                   @ModelAttribute Query query,@ModelAttribute Location location,
                                                   @RequestParam(defaultValue="false") boolean focus) {
        return Result.ok(queries.history(actor,dates.month(month),query,location,focus));
    }

    @PostMapping("/changes")
    Result<JsonNode> change(@AuthenticationPrincipal CurrentUser actor,@PathVariable String month,
                            @RequestBody JsonNode command) {
        return Result.ok(changes.change(actor,dates.month(month),command));
    }
}
