package com.prdmanage.module.performance.review;

import com.prdmanage.common.*;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/performance/reviews")
public class MonthlyReviewController {
    private final ReviewAccessPolicy access;
    private final ReviewTypes dates;
    private final ReviewQueryService previews;
    private final ReviewEvidenceService evidence;
    private final MonthlyReviewService reviews;
    private final ReviewFreezeService freeze;
    private final ReviewRefreshStatusService refresh;
    public MonthlyReviewController(ReviewEvidenceService evidence,MonthlyReviewService reviews,ReviewFreezeService freeze,
            ReviewAccessPolicy access,ReviewTypes dates,ReviewQueryService previews,ReviewRefreshStatusService refresh) {
        this.refresh=refresh;
        this.evidence=evidence; this.reviews=reviews; this.freeze=freeze;
        this.access=access; this.dates=dates; this.previews=previews;
    }

    @GetMapping("/{month}/refresh-status")
    Result<ReviewRefreshTypes.Status> status(@AuthenticationPrincipal CurrentUser actor,@PathVariable String month,
            @RequestParam(required=false) Long previousRevision, jakarta.servlet.http.HttpServletResponse response) {
        response.setHeader("Cache-Control","private, no-store");
        var target="current".equals(month)?dates.current():dates.month(month);
        return Result.ok(refresh.status(actor,target,previousRevision));
    }

    @GetMapping
    Result<?> list(@AuthenticationPrincipal CurrentUser actor,@RequestParam String month,
            @RequestParam(required=false) String roleCode,@RequestParam(required=false) String q,
            @RequestParam(defaultValue="1") int pageNum,@RequestParam(defaultValue="20") int pageSize) {
        access.view(actor);
        return Result.ok(previews.list(actor,dates.month(month),roleCode,q,pageNum,pageSize));
    }

    @GetMapping("/{month}/users/{userId}")
    Result<?> sheet(@AuthenticationPrincipal CurrentUser actor,@PathVariable String month,@PathVariable long userId,
                     @RequestParam(required=false) String revision) {
        access.person(actor,userId);
        return Result.ok(previews.sheet(actor,dates.month(month),userId,revision));
    }

    @PostMapping("/{month}/calculate")
    Result<?> calculate(@AuthenticationPrincipal CurrentUser actor,@PathVariable String month,
            @RequestBody java.util.Map<String,String> body) {
        return Result.ok(reviews.calculate(actor,dates.month(month),body));
    }

    @PostMapping("/{month}/freeze")
    Result<?> freeze(@AuthenticationPrincipal CurrentUser actor,@PathVariable String month,
            @RequestBody java.util.Map<String,String> body) {
        return Result.ok(freeze.freeze(actor,dates.month(month),body));
    }

    @com.prdmanage.module.access.UpdateAction
    @PostMapping("/{month}/users/{userId}/events")
    Result<?> events(@AuthenticationPrincipal CurrentUser actor,@PathVariable String month,@PathVariable long userId,
            @RequestBody com.fasterxml.jackson.databind.JsonNode body) {
        return Result.ok(reviews.events(actor,dates.month(month),userId,body));
    }

    @GetMapping("/{month}/users/{userId}/lines/{indicator}")
    Result<?> evidence(@AuthenticationPrincipal CurrentUser actor,@PathVariable String month,
            @PathVariable long userId,@PathVariable String indicator,@RequestParam String revision,
            @RequestParam(required=false) String periodVersion,
            @RequestParam(defaultValue="1") int pageNum,@RequestParam(defaultValue="20") int pageSize) {
        return Result.ok(evidence.evidence(actor,dates.month(month),userId,indicator,revision,periodVersion,pageNum,pageSize));
    }
}
