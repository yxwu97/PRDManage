package com.prdmanage.module.export;

import com.prdmanage.common.CurrentUser;
import jakarta.validation.Valid;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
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

    ExportController(ExportService service, ExportFileWriter writer) {
        this.service = service;
        this.writer = writer;
    }

    @PostMapping("/api/{resource}/exports")
    ResponseEntity<StreamingResponseBody> export(@AuthenticationPrincipal CurrentUser actor,
                                                  @PathVariable String resource,
                                                  @Valid @RequestBody ExportRequest request) {
        ExportResource key = ExportResource.fromPath(resource);
        var result = service.collect(actor, key, request);
        boolean spreadsheet = request.format() == ExportRequest.Format.XLSX;
        String filename = key.path() + "." + request.format().name().toLowerCase(Locale.ROOT);
        return ResponseEntity.ok().contentType(spreadsheet ? XLSX : CSV).cacheControl(CacheControl.noStore().cachePrivate())
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment().filename(filename).build().toString())
                .header("X-Content-Type-Options", "nosniff")
                .body(output -> writer.write(request.format(), result, output));
    }
}
