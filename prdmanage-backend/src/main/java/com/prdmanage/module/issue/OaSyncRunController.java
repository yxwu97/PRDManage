package com.prdmanage.module.issue;

import com.fasterxml.jackson.databind.JsonNode;
import com.prdmanage.common.CurrentUser;
import com.prdmanage.common.Result;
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
    private final OaSyncRunService runs;
    private final OaSyncFailureExport failures;
    OaSyncRunController(OaSyncRunService runs, OaSyncFailureExport failures) {
        this.runs = runs;
        this.failures = failures;
    }

    @PostMapping
    ResponseEntity<Result<OaSyncRunService.Started>> start(@AuthenticationPrincipal CurrentUser actor,
                                                           @RequestBody(required = false) StartRequest input) {
        String overrideStartDate = input == null ? null : input.overrideStartDate();
        return ResponseEntity.accepted().body(Result.ok(runs.start(actor, overrideStartDate)));
    }

    @PostMapping("/{runId}/cancel")
    Result<OaSyncRunMapper.Snapshot> cancel(@PathVariable String runId, @AuthenticationPrincipal CurrentUser actor) {
        return Result.ok(runs.cancel(IssueChecks.id(runId, "runId"), actor));
    }

    @GetMapping("/latest")
    Result<OaSyncRunMapper.Snapshot> latest() {
        return Result.ok(runs.latest());
    }

    @GetMapping("/{runId}")
    Result<OaSyncRunMapper.Snapshot> get(@PathVariable String runId) {
        return Result.ok(runs.get(IssueChecks.id(runId, "runId")));
    }

    @GetMapping("/{runId}/failures.xlsx")
    ResponseEntity<StreamingResponseBody> download(@PathVariable String runId) {
        var snapshot = failures.requireExportable(IssueChecks.id(runId, "runId"));
        return ResponseEntity.ok().contentType(XLSX).cacheControl(CacheControl.noStore())
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment()
                        .filename("oa-sync-" + runId + "-failures.xlsx").build().toString())
                .header("X-Content-Type-Options", "nosniff")
                .body(output -> failures.write(snapshot, output));
    }
}
