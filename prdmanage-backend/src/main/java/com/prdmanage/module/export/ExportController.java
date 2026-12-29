package com.prdmanage.module.export;

import com.fasterxml.jackson.databind.JsonNode;
import com.prdmanage.common.ApiException;
import com.prdmanage.common.CurrentUser;
import com.prdmanage.module.system.SecurityAuditEvents;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody;

@RestController
class ExportController {

    private static final MediaType CSV = new MediaType("text", "csv", StandardCharsets.UTF_8);
    private static final MediaType XLSX = MediaType.valueOf(
            "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");
    private final ExportService service;
    private final ExportFileWriter writer;
    private final SecurityAuditEvents audit;

    ExportController(ExportService service, ExportFileWriter writer, SecurityAuditEvents audit) {
        this.service = service;
        this.writer = writer;
        this.audit = audit;
    }

    @PostMapping("/api/{resource}/exports")
    ResponseEntity<StreamingResponseBody> export(@AuthenticationPrincipal CurrentUser actor,
                                                  @PathVariable String resource,
                                                  @Valid @RequestBody ExportRequest request) {
        ExportResource key = ExportResource.fromPath(resource);
        var result = service.collect(actor, key, request);
        audit.tableExport(actor.id(), key, request, result.rows().size());
        boolean spreadsheet = request.format() == ExportRequest.Format.XLSX;
        String prefix = key.path();
        if (key == ExportResource.PRESALES_SUPPORTS && request.filters() != null) {
            String workflow = request.filters().path("workflowType").asText("SER01");
            if (!"SER01".equals(workflow)) prefix += "-" + workflow;
        }
        String filename = prefix + "." + request.format().name().toLowerCase(Locale.ROOT);
        return ResponseEntity.ok().contentType(spreadsheet ? XLSX : CSV).cacheControl(CacheControl.noStore().cachePrivate())
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment().filename(filename).build().toString())
                .header("X-Content-Type-Options", "nosniff")
                .body(output -> writer.write(request.format(), result, output));
    }

    @PostMapping("/api/exports")
    ResponseEntity<StreamingResponseBody> exportResource(@AuthenticationPrincipal CurrentUser actor,
                                                       @Valid @RequestBody ResourceExport request) {
        if (ExportResource.fromPath(request.resource()) == null) {
            throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "VALIDATION_FAILED", "未知导出资源");
        }
        return export(actor, request.resource(), new ExportRequest(request.filters(), request.sort(),
                request.scope(), request.format(), request.pageNum(), request.pageSize()));
    }

    record ResourceExport(@NotNull String resource, JsonNode filters, JsonNode sort,
                       @NotNull ExportRequest.Scope scope, @NotNull ExportRequest.Format format,
                       Integer pageNum, Integer pageSize) {}
}
