package com.prdmanage.module.performance.adjustment;

import static com.prdmanage.module.performance.adjustment.PerformanceAdjustmentTypes.*;

import com.prdmanage.common.CurrentUser;
import com.prdmanage.common.PageResult;
import com.prdmanage.common.Result;
import com.prdmanage.module.performance.review.ReviewAdjustmentTypes.Context;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/performance-adjustments")
class PerformanceAdjustmentController {
    private final PerformanceAdjustmentService service;
    private final PerformanceAdjustmentWizardService wizard;

    PerformanceAdjustmentController(PerformanceAdjustmentService service, PerformanceAdjustmentWizardService wizard) {
        this.service = service;
        this.wizard = wizard;
    }

    @GetMapping("/context")
    Result<Context> context(@AuthenticationPrincipal CurrentUser actor,@RequestParam(required=false) String legacyMonth,
                            jakarta.servlet.http.HttpServletResponse response) {
        response.setHeader("Cache-Control","private, no-store");
        return Result.ok(service.context(actor,legacyMonth));
    }

    @GetMapping
    Result<PageResult<AdjustmentRow>> list(@AuthenticationPrincipal CurrentUser actor,
            @RequestParam(required = false) String assessmentMonth,
            @RequestParam(required = false) ModuleType moduleType,
            @RequestParam(required = false) @Positive Long userId,
            @RequestParam(required = false) @Size(max = 120) String q,
            @RequestParam(defaultValue = "1") int pageNum, @RequestParam(defaultValue = "10") int pageSize) {
        return Result.ok(service.list(actor, new AdjustmentQuery(assessmentMonth, moduleType, userId, q, pageNum, pageSize)));
    }

    @GetMapping("/people")
    Result<PageResult<ArchivePerson>> people(@AuthenticationPrincipal CurrentUser actor,
            @RequestParam String assessmentMonth, @RequestParam(required = false) @Positive Long userId,
            @RequestParam(required = false) @Size(max = 120) String q,
            @RequestParam(defaultValue = "1") int pageNum, @RequestParam(defaultValue = "20") int pageSize,
            jakarta.servlet.http.HttpServletResponse response) {
        response.setHeader("Cache-Control", "private, no-store");
        return Result.ok(service.people(actor, assessmentMonth, userId, q, pageNum, pageSize));
    }

    @GetMapping("/{id}")
    Result<AdjustmentDetail> get(@AuthenticationPrincipal CurrentUser actor, @PathVariable @Positive long id) {
        return Result.ok(service.get(actor, id));
    }

    @GetMapping("/business-options")
    Result<PageResult<BusinessOption>> options(@AuthenticationPrincipal CurrentUser actor,
            @RequestParam ModuleType moduleType, @RequestParam(required = false) @Size(max = 120) String q,
            @RequestParam(required = false) @Positive Long businessId,
            @RequestParam(defaultValue = "1") int pageNum, @RequestParam(defaultValue = "10") int pageSize) {
        return Result.ok(service.businessOptions(actor, moduleType, q, businessId, pageNum, pageSize));
    }

    @GetMapping("/user-month")
    Result<UserMonthAdjustments> userMonth(@AuthenticationPrincipal CurrentUser actor,
            @RequestParam String assessmentMonth, @RequestParam @Positive long userId,
            @RequestParam(defaultValue = "1") int pageNum, @RequestParam(defaultValue = "10") int pageSize) {
        return Result.ok(wizard.userMonth(actor, assessmentMonth, userId, pageNum, pageSize));
    }

    @GetMapping("/wizard-candidates")
    Result<PageResult<WizardCandidate>> wizardCandidates(@AuthenticationPrincipal CurrentUser actor,
            @RequestParam String assessmentMonth, @RequestParam ModuleType moduleType, @RequestParam @Positive long userId,
            @RequestParam(defaultValue = "OVERDUE") CandidateCategory category,
            @RequestParam(required = false) @Size(max = 120) String q,
            @RequestParam(defaultValue = "1") int pageNum, @RequestParam(defaultValue = "10") int pageSize) {
        return Result.ok(wizard.candidates(actor, new WizardQuery(assessmentMonth, moduleType, userId, category,
                q, pageNum, pageSize)));
    }

    @GetMapping("/business-history")
    Result<BusinessAdjustmentHistory> businessHistory(@AuthenticationPrincipal CurrentUser actor,
            @RequestParam BusinessHistoryMode mode, @RequestParam ModuleType moduleType,
            @RequestParam @Positive long businessId, @RequestParam(required = false) String assessmentMonth,
            @RequestParam(required = false) String userId) {
        return Result.ok(wizard.businessHistory(actor, mode, moduleType, businessId, assessmentMonth, userId));
    }

    @GetMapping("/lookup")
    Result<AdjustmentLookup> lookup(@AuthenticationPrincipal CurrentUser actor, @RequestParam String assessmentMonth,
            @RequestParam ModuleType moduleType, @RequestParam @Positive long userId,
            @RequestParam(required = false) @Positive Long businessId) {
        return Result.ok(wizard.lookup(actor, new AdjustmentKey(assessmentMonth, moduleType, userId, businessId)));
    }

    @PostMapping
    Result<AdjustmentDetail> create(@AuthenticationPrincipal CurrentUser actor, @Valid @RequestBody AdjustmentWrite input) {
        return Result.ok(service.create(actor, input));
    }

    @com.prdmanage.module.access.UpdateAction
    @PostMapping("/{id}")
    Result<AdjustmentDetail> update(@AuthenticationPrincipal CurrentUser actor, @PathVariable @Positive long id,
                                 @Valid @RequestBody AdjustmentWrite input) {
        return Result.ok(service.update(actor, id, input));
    }

    @DeleteMapping("/{id}")
    Result<Void> delete(@AuthenticationPrincipal CurrentUser actor, @PathVariable @Positive long id,
                        @RequestParam @PositiveOrZero long version) {
        service.delete(actor, id, version);
        return Result.ok(null);
    }
}
