package com.prdmanage.module.presales;

import com.fasterxml.jackson.databind.JsonNode;
import com.prdmanage.module.presales.OaPresalesSettingsService.Mode;
import com.prdmanage.module.presales.PresalesTypes.Workflow;
import org.springframework.web.bind.annotation.RequestParam;
import com.prdmanage.common.CurrentUser;
import com.prdmanage.common.Result;
import com.prdmanage.module.system.SecurityAuditEvents;
import com.prdmanage.module.system.SecurityAuditEvents.FailureSource;
import com.prdmanage.module.issue.IssueChecks;
import com.prdmanage.module.issue.OaSyncFailureExport;
import com.prdmanage.module.issue.OaSyncRunMapper;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody;

@RestController
@RequestMapping("/api/oa-sync/presales")
class OaPresalesSyncController {
    record StartRequest(JsonNode startDate, String mode) {
        Mode resolvedMode(String date) {
            if (mode == null) return date == null ? Mode.DEFAULT : Mode.INCREMENTAL;
            Mode value;
            try {
                value = Mode.valueOf(mode);
            } catch (IllegalArgumentException error) {
                throw IssueChecks.field("mode", "不支持的同步方式");
            }
            if ((value == Mode.INCREMENTAL) != (date != null)) {
                throw IssueChecks.field("startDate", "仅指定日期同步需要起始日期");
            }
            return value;
        }

        String overrideStartDate() {
            if (!IssueChecks.present(startDate)) return null;
            if (!startDate.isTextual()) {
                throw IssueChecks.field("startDate", "查询起始日期须为有效的 YYYY-MM-DD 日期");
            }
            return startDate.textValue();
        }
    }

    private static final MediaType XLSX = MediaType.valueOf("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");
    private final OaPresalesSyncRunService runs;
    private final OaSyncFailureExport failures;
    private final OaPresalesSettingsService settings;

    private final SecurityAuditEvents audit;

    OaPresalesSyncController(OaPresalesSyncRunService runs, OaPresalesSettingsService settings,
                             SecurityAuditEvents audit) {
        this.audit = audit;
        this.runs = runs;
        this.failures = runs.failureExport();
        this.settings = settings;
    }

    @GetMapping("/settings")
    Result<OaPresalesSettingsService.Settings> settings(@RequestParam(required = false) String workflowType) {
        return Result.ok(settings.get(Workflow.parse(workflowType)));
    }

    @com.prdmanage.module.access.UpdateAction
    @PostMapping("/settings")
    Result<OaPresalesSettingsService.Settings> settings(@RequestParam(required = false) String workflowType, @AuthenticationPrincipal CurrentUser actor,
                                                        @RequestBody OaPresalesSettingsService.Write input) {
        return Result.ok(settings.save(actor, input, Workflow.parse(workflowType)));
    }

    @PostMapping("/runs")
    ResponseEntity<Result<OaPresalesSyncRunService.Started>> start(@RequestParam(required = false) String workflowType, @AuthenticationPrincipal CurrentUser actor,
                                                           @RequestBody(required = false) StartRequest input) {
        String overrideStartDate = input == null ? null : input.overrideStartDate();
        return ResponseEntity.accepted().body(Result.ok(runs.start(actor, Workflow.parse(workflowType),
                input == null ? Mode.DEFAULT : input.resolvedMode(overrideStartDate), overrideStartDate)));
    }

    @PostMapping("/runs/{runId}/cancel")
    Result<OaSyncRunMapper.Snapshot> cancel(@RequestParam(required = false) String workflowType, @PathVariable String runId, @AuthenticationPrincipal CurrentUser actor) {
        return Result.ok(runs.cancel(IssueChecks.id(runId, "runId"), actor, Workflow.parse(workflowType)));
    }

    @GetMapping("/runs/latest")
    Result<OaSyncRunMapper.Snapshot> latest(@RequestParam(required = false) String workflowType) {
        return Result.ok(runs.latest(Workflow.parse(workflowType)));
    }

    @GetMapping("/runs/{runId}")
    Result<OaSyncRunMapper.Snapshot> get(@RequestParam(required = false) String workflowType, @PathVariable String runId) {
        return Result.ok(runs.get(IssueChecks.id(runId, "runId"), Workflow.parse(workflowType)));
    }

    @GetMapping("/runs/{runId}/failures.xlsx")
    ResponseEntity<StreamingResponseBody> download(@RequestParam(required = false) String workflowType, @PathVariable String runId, @AuthenticationPrincipal CurrentUser actor) {
        long id = IssueChecks.id(runId, "runId");
        runs.get(id, Workflow.parse(workflowType));
        var snapshot = failures.requireExportable(id);
        audit.failureExport(actor.id(), FailureSource.PRESALES_OA_SYNC_RUN, id);
        return ResponseEntity.ok().contentType(XLSX).cacheControl(CacheControl.noStore())
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment()
                        .filename("oa-presales-sync-" + runId + "-failures.xlsx").build().toString())
                .header("X-Content-Type-Options", "nosniff")
                .body(output -> failures.write(snapshot, output));
    }
}
