package com.prdmanage.module.performance;

import static com.prdmanage.module.performance.PerformanceTypes.*;

import com.prdmanage.common.CurrentUser;
import com.prdmanage.common.PageResult;
import com.prdmanage.common.Result;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/performance")
class PerformanceController {

    private final PerformanceService service;

    PerformanceController(PerformanceService service) {
        this.service = service;
    }

    @GetMapping
    Result<MonthPage> list(@AuthenticationPrincipal CurrentUser actor,
                           @RequestParam(required = false) String month,
                           @RequestParam(required = false) @Size(max = 120) String q,
                           @RequestParam(defaultValue = "false") boolean includeInactive,
                           @RequestParam(defaultValue = "1") int pageNum,
                           @RequestParam(defaultValue = "10") int pageSize) {
        return Result.ok(service.list(actor, month, q, includeInactive, pageNum, pageSize));
    }

    @GetMapping("/users/{userId}/score-detail")
    Result<ScoreDetail> scoreDetail(@AuthenticationPrincipal CurrentUser actor, @PathVariable @Positive long userId,
                                    @RequestParam(required = false) String month) {
        return Result.ok(service.scoreDetail(actor, userId, month));
    }

    @GetMapping("/users/{userId}/issues")
    Result<PageResult<Issue>> issues(@AuthenticationPrincipal CurrentUser actor, @PathVariable @Positive long userId,
                                    @RequestParam(required = false) String month, @RequestParam String metric,
                                    @RequestParam(defaultValue = "1") int pageNum,
                                    @RequestParam(defaultValue = "10") int pageSize) {
        return Result.ok(service.issues(actor, userId, month, metric, pageNum, pageSize));
    }
}
