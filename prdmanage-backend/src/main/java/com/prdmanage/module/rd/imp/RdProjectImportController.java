package com.prdmanage.module.rd.imp;

import com.prdmanage.common.CurrentUser;
import com.prdmanage.common.Result;
import com.prdmanage.module.rd.imp.RdImportTypes.RdImportRun;
import jakarta.validation.constraints.Positive;
import java.util.List;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody;

@Validated
@RestController
@RequestMapping("/api/rd-projects/imports")
class RdProjectImportController {
    private static final MediaType XLSX = MediaType.parseMediaType(
            "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");

    private final RdProjectImportService imports;
    private final RdProjectImportFailureExport failures;

    RdProjectImportController(RdProjectImportService imports, RdProjectImportFailureExport failures) {
        this.imports = imports;
        this.failures = failures;
    }

    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    Result<RdImportRun> start(@AuthenticationPrincipal CurrentUser actor, @RequestPart("file") MultipartFile workbook,
                              @RequestPart(value = "attachments", required = false) List<MultipartFile> attachments) {
        return Result.ok(imports.start(actor, workbook, attachments));
    }

    @GetMapping("/latest")
    Result<RdImportRun> latest() {
        return Result.ok(imports.latest());
    }

    @GetMapping("/{runId}")
    Result<RdImportRun> get(@PathVariable @Positive long runId) {
        return Result.ok(imports.get(runId));
    }

    @GetMapping("/{runId}/failures.xlsx")
    ResponseEntity<StreamingResponseBody> download(@PathVariable @Positive long runId) {
        failures.requireExportable(runId);
        return ResponseEntity.ok().contentType(XLSX)
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment()
                        .filename("rd-project-import-" + runId + "-failures.xlsx").build().toString())
                .body(output -> failures.write(runId, output));
    }
}
