package com.prdmanage.module.performance;

import static com.prdmanage.module.performance.PerformanceTypes.*;

import com.prdmanage.common.CurrentUser;
import com.prdmanage.common.PageResult;
import com.prdmanage.common.Result;
import java.util.List;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/performance")
class PerformanceController {

    private final PerformanceService service;
    private final PerformanceAnalysisService analysis;

    PerformanceController(PerformanceService service, PerformanceAnalysisService analysis) {
        this.service = service;
        this.analysis = analysis;
    }

    @GetMapping
    Result<MonthPage<Row>> list(@AuthenticationPrincipal CurrentUser actor,
                                @RequestParam(required = false) String month,
                                @RequestParam(required = false) @Size(max = 120) String q,
                                @RequestParam(defaultValue = "false") boolean includeInactive,
                                @RequestParam(defaultValue = "false") boolean includeDeparted,
                                @RequestParam(defaultValue = "1") int pageNum,
                                @RequestParam(defaultValue = "10") int pageSize) {
        return Result.ok(service.list(actor, month, q, includeInactive, includeDeparted, pageNum, pageSize));
    }

    @GetMapping("/tasks")
    Result<MonthPage<TaskRow>> tasks(@AuthenticationPrincipal CurrentUser actor,
                                     @RequestParam(required = false) String month,
                                     @RequestParam(required = false) @Size(max = 120) String q,
                                     @RequestParam(defaultValue = "false") boolean includeInactive,
                                     @RequestParam(defaultValue = "false") boolean includeDeparted,
                                     @RequestParam(defaultValue = "1") int pageNum,
                                     @RequestParam(defaultValue = "10") int pageSize) {
        return Result.ok(service.tasks(actor, month, q, includeInactive, includeDeparted, pageNum, pageSize));
    }

    @GetMapping("/people")
    Result<PageResult<Person>> people(@AuthenticationPrincipal CurrentUser actor,
                                      @RequestParam(required = false) @Size(max = 120) String q,
                                      @RequestParam(defaultValue = "false") boolean includeInactive,
                                      @RequestParam(defaultValue = "false") boolean includeDeparted,
                                      @RequestParam(defaultValue = "1") int pageNum,
                                      @RequestParam(defaultValue = "10") int pageSize) {
        return Result.ok(service.people(actor, q, includeInactive, includeDeparted, pageNum, pageSize));
    }

    @GetMapping("/analysis")
    Result<Analysis> analysis(@AuthenticationPrincipal CurrentUser actor, @RequestParam MultiValueMap<String, String> parameters,
                              @RequestParam(required = false) String month, @RequestParam(defaultValue = "TOTAL") String dimension,
                              @RequestParam(required = false) String compareUserId,
                              @RequestParam(defaultValue = "false") boolean includeInactive,
                              @RequestParam(defaultValue = "false") boolean includeDeparted) {
        var trendUserIds = parameters.getOrDefault("trendUserIds", List.of());
        var query = AnalysisQuery.parse(month, dimension, trendUserIds, compareUserId, includeInactive, includeDeparted);
        return Result.ok(analysis.analyze(actor, query));
    }

    @GetMapping("/users/{userId}/score-detail")
    Result<ScoreDetail> scoreDetail(@AuthenticationPrincipal CurrentUser actor, @PathVariable @Positive long userId,
                                    @RequestParam(required = false) String month) {
        return Result.ok(service.scoreDetail(actor, userId, month));
    }

    @GetMapping("/users/{userId}/task-score-detail")
    Result<TaskScoreDetail> taskScoreDetail(@AuthenticationPrincipal CurrentUser actor, @PathVariable @Positive long userId,
                                            @RequestParam(required = false) String month) {
        return Result.ok(service.taskScoreDetail(actor, userId, month));
    }

    @GetMapping("/users/{userId}/adjustments")
    Result<MonthlyAdjustments> monthlyAdjustments(@AuthenticationPrincipal CurrentUser actor,
                                                 @PathVariable @Positive long userId,
                                                 @RequestParam String month, @RequestParam String dimension) {
        return Result.ok(service.monthlyAdjustments(actor, userId, month, AdjustmentDimension.parse(dimension)));
    }

    @GetMapping("/users/{userId}/tasks")
    Result<PageResult<PerformanceTaskMapper.ArchivedTask>> archivedTasks(@AuthenticationPrincipal CurrentUser actor,
            @PathVariable @Positive long userId, @RequestParam String month, @RequestParam String metric,
            @RequestParam(defaultValue="1") int pageNum, @RequestParam(defaultValue="10") int pageSize) {
        return Result.ok(service.archivedTasks(actor,userId,month,metric,pageNum,pageSize));
    }

    @GetMapping("/users/{userId}/issues")
    Result<PageResult<Issue>> issues(@AuthenticationPrincipal CurrentUser actor, @PathVariable @Positive long userId,
                                    @RequestParam(required = false) String month, @RequestParam String metric,
                                    @RequestParam(defaultValue = "1") int pageNum,
                                    @RequestParam(defaultValue = "10") int pageSize) {
        return Result.ok(service.issues(actor, userId, month, metric, pageNum, pageSize));
    }
}
