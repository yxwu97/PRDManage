package com.prdmanage.module.overview;

import static com.prdmanage.module.overview.OverviewTypes.*;

import com.prdmanage.common.CurrentUser;
import com.prdmanage.common.Result;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
class OverviewController {
    private final WorkbenchService workbench;
    private final WorkbenchIssueService workbenchIssues;
    private final CockpitService cockpit;

    OverviewController(WorkbenchService workbench, WorkbenchIssueService workbenchIssues, CockpitService cockpit) {
        this.workbench = workbench;
        this.workbenchIssues = workbenchIssues;
        this.cockpit = cockpit;
    }

    @GetMapping("/api/workbench")
    Result<Workbench> workbench(@AuthenticationPrincipal CurrentUser user, @ModelAttribute WorkQuery filters) {
        return Result.ok(workbench.load(user, filters));
    }

    @GetMapping("/api/workbench/issues")
    Result<WorkbenchIssues> workbenchIssues(@AuthenticationPrincipal CurrentUser user,
                                            @ModelAttribute WorkbenchIssueQuery filters) {
        return Result.ok(workbenchIssues.load(user, filters));
    }

    @GetMapping("/api/cockpit/projects")
    Result<Projects> projects(@AuthenticationPrincipal CurrentUser user, @ModelAttribute ProjectsQuery filters) {
        return Result.ok(cockpit.projects(user, filters));
    }

    @GetMapping("/api/cockpit/overview")
    Result<Cockpit> overview(@AuthenticationPrincipal CurrentUser user, @ModelAttribute ProjectQuery filters) {
        return Result.ok(cockpit.overview(user, filters));
    }

    @GetMapping("/api/cockpit/issue-metrics")
    Result<IssueMetrics> issueMetrics(@AuthenticationPrincipal CurrentUser user,
                                      @RequestParam MultiValueMap<String, String> parameters) {
        return Result.ok(cockpit.issueMetrics(user, metricsQuery(parameters, scalar(parameters, "ownerId"))));
    }

    @GetMapping("/api/cockpit/presales-metrics")
    Result<PresalesMetrics> presalesMetrics(@AuthenticationPrincipal CurrentUser user,
                                           @RequestParam MultiValueMap<String, String> parameters) {
        return Result.ok(cockpit.presalesMetrics(user, metricsQuery(parameters, null)));
    }

    private static IssueMetricsQuery metricsQuery(MultiValueMap<String, String> parameters, String ownerId) {
        return new IssueMetricsQuery(scalar(parameters, "projectType"), scalar(parameters, "projectId"),
                parameters.get("ownerIds"), ownerId, scalar(parameters, "unassigned"),
                scalar(parameters, "includeTotal"), scalar(parameters, "includeInactive"));
    }

    private static String scalar(MultiValueMap<String, String> parameters, String key) {
        var values = parameters.get(key);
        return values == null ? null : String.join(",", values);
    }

    @GetMapping("/api/cockpit/alerts")
    Result<Alerts> alerts(@AuthenticationPrincipal CurrentUser user, @ModelAttribute AlertQuery filters) {
        return Result.ok(cockpit.alerts(user, filters));
    }
}
