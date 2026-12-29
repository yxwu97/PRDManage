package com.prdmanage.module.issue;

import com.fasterxml.jackson.databind.JsonNode;
import com.prdmanage.common.CurrentUser;
import com.prdmanage.common.Result;
import com.prdmanage.module.system.SecurityAuditEvents;
import com.prdmanage.module.system.SecurityAuditEvents.FailureSource;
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
@RequestMapping("/api/oa-sync/runs")
class OaSyncRunController {
    record StartRequest(JsonNode startDate) {
        String overrideStartDate() {
            if (!IssueChecks.present(startDate)) return null;
            if (!startDate.isTextual()) {
                throw IssueChecks.field("startDate", "查询起始日期须为有效的 YYYY-MM-DD 日期");
            }
            return startDate.textValue();
        }
    }

    private static final MediaType XLSX = MediaType.valueOf("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");
    private final OaSyncSettingsService settings;
    private final OaSyncRunService runs;
    private final OaSyncFailureExport failures;
    private final SecurityAuditEvents audit;

    OaSyncRunController(OaSyncRunService runs, OaSyncFailureExport failures,
                        SecurityAuditEvents audit, OaSyncSettingsService settings) {
        this.settings = settings;
        this.audit = audit;
        this.runs = runs;
        this.failures = failures;
    }

    @PostMapping
    ResponseEntity<Result<OaSyncRunService.Started>> start(@AuthenticationPrincipal CurrentUser actor,
                                                           @RequestBody(required = false) StartRequest input) {
        settings.requireManager(actor);
        String overrideStartDate = input == null ? null : input.overrideStartDate();
        return ResponseEntity.accepted().body(Result.ok(runs.start(actor, overrideStartDate)));
    }

    @PostMapping("/{runId}/cancel")
    Result<OaSyncRunMapper.Snapshot> cancel(@PathVariable String runId, @AuthenticationPrincipal CurrentUser actor) {
        settings.requireManager(actor);
        return Result.ok(runs.cancel(IssueChecks.id(runId, "runId"), actor));
    }

    @GetMapping("/latest")
    Result<OaSyncRunMapper.Snapshot> latest(@AuthenticationPrincipal CurrentUser actor) {
        settings.requireManager(actor);
        return Result.ok(runs.latest());
    }

    @GetMapping("/{runId}")
    Result<OaSyncRunMapper.Snapshot> get(@PathVariable String runId, @AuthenticationPrincipal CurrentUser actor) {
        settings.requireManager(actor);
        return Result.ok(runs.get(IssueChecks.id(runId, "runId")));
    }

    @GetMapping("/{runId}/failures.xlsx")
    ResponseEntity<StreamingResponseBody> download(@PathVariable String runId, @AuthenticationPrincipal CurrentUser actor) {
        settings.requireManager(actor);
        long id = IssueChecks.id(runId, "runId");
        var snapshot = failures.requireExportable(id);
        audit.failureExport(actor.id(), FailureSource.OA_SYNC_RUN, id);
        return ResponseEntity.ok().contentType(XLSX).cacheControl(CacheControl.noStore())
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment()
                        .filename("oa-sync-" + runId + "-failures.xlsx").build().toString())
                .header("X-Content-Type-Options", "nosniff")
                .body(output -> failures.write(snapshot, output));
    }
}
