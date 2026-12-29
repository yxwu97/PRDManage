package com.prdmanage.module.performance.review;

import com.fasterxml.jackson.databind.JsonNode;
import com.prdmanage.common.*;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/performance/reviews")
public class ReviewFeedbackController {
    private final ReviewFeedbackService feedback;
    private final ReviewTypes dates;
    public ReviewFeedbackController(ReviewFeedbackService feedback,ReviewTypes dates) {
        this.feedback=feedback; this.dates=dates;
    }
    @PatchMapping("/{month}/users/{userId}/feedback")
    Result<?> save(@AuthenticationPrincipal CurrentUser actor,@PathVariable String month,@PathVariable long userId,
                   @RequestBody JsonNode body) {
        return Result.ok(feedback.save(actor,dates.month(month),userId,body));
    }
}
