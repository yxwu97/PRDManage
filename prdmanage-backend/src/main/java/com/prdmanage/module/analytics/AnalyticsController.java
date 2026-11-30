package com.prdmanage.module.analytics;

import static com.prdmanage.module.analytics.AnalyticsTypes.*;

import com.prdmanage.common.ApiException;
import com.prdmanage.common.CurrentUser;
import com.prdmanage.common.Result;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/analytics")
class AnalyticsController {
    private final AnalyticsService service;

    AnalyticsController(AnalyticsService service) {
        this.service = service;
    }

    @GetMapping("/project-issues")
    Result<IssueRanking> projectIssues(@AuthenticationPrincipal CurrentUser actor,
                                      @RequestParam(required = false) String projectType,
                                      @RequestParam(required = false) String sortBy) {
        return Result.ok(service.projectIssues(actor, parse(projectType, ProjectDimension.INTEGRATION_PROJECT, "projectType"),
                parse(sortBy, RankingSort.TOTAL, "sortBy")));
    }

    @GetMapping("/product-issues")
    Result<IssueRanking> productIssues(@AuthenticationPrincipal CurrentUser actor,
                                      @RequestParam(required = false) String productType,
                                      @RequestParam(required = false) String sortBy) {
        return Result.ok(service.productIssues(actor, parse(productType, ProductDimension.HARDWARE_PRODUCT, "productType"),
                parse(sortBy, RankingSort.TOTAL, "sortBy")));
    }

    @GetMapping("/project-presales")
    Result<IssueRanking> projectPresales(@AuthenticationPrincipal CurrentUser actor,
                                        @RequestParam(required = false) String projectType,
                                        @RequestParam(required = false) String sortBy) {
        return Result.ok(service.projectPresales(actor,
                parse(projectType, ProjectDimension.INTEGRATION_PROJECT, "projectType"),
                parse(sortBy, RankingSort.TOTAL, "sortBy")));
    }

    @GetMapping("/product-presales")
    Result<IssueRanking> productPresales(@AuthenticationPrincipal CurrentUser actor,
                                        @RequestParam(required = false) String productType,
                                        @RequestParam(required = false) String sortBy) {
        return Result.ok(service.productPresales(actor,
                parse(productType, ProductDimension.HARDWARE_PRODUCT, "productType"),
                parse(sortBy, RankingSort.TOTAL, "sortBy")));
    }

    @GetMapping("/presales-trends")
    Result<PresalesTrendAnalytics> presalesTrends(@AuthenticationPrincipal CurrentUser actor,
                                                 @RequestParam(required = false) String volumeGranularity,
                                                 @RequestParam(required = false) String volumeYear,
                                                 @RequestParam(required = false) String statusGranularity,
                                                 @RequestParam(required = false) String statusYear) {
        return Result.ok(service.presalesTrends(actor,
                parse(volumeGranularity, TrendGranularity.MONTH, "volumeGranularity"), year(volumeYear, "volumeYear"),
                parse(statusGranularity, TrendGranularity.MONTH, "statusGranularity"), year(statusYear, "statusYear")));
    }

    private static Integer year(String value, String field) {
        if (value == null) return null;
        if (value.matches("[1-9][0-9]{3}")) return Integer.valueOf(value);
        throw invalid(field, "年份须在 1000 至 9999 之间");
    }

    private static <E extends Enum<E>> E parse(String value, E fallback, String field) {
        if (value == null) {
            return fallback;
        }
        try {
            return Enum.valueOf(fallback.getDeclaringClass(), value);
        } catch (IllegalArgumentException ignored) {
            throw invalid(field, "不支持该统计筛选值");
        }
    }

    private static ApiException invalid(String field, String message) {
        return new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "VALIDATION_FAILED", message,
                Map.of("fieldErrors", Map.of(field, message)), null);
    }
}
