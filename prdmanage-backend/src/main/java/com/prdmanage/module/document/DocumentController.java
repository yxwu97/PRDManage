package com.prdmanage.module.document;

import com.prdmanage.common.CurrentUser;
import com.prdmanage.common.PageResult;
import com.prdmanage.common.Result;
import com.prdmanage.module.access.CollaborationPage;
import com.prdmanage.module.access.TargetType;
import com.prdmanage.module.document.DocumentQueries.Filter;
import com.prdmanage.module.document.DocumentTypes.Append;
import com.prdmanage.module.document.DocumentTypes.BatchResult;
import com.prdmanage.module.document.DocumentTypes.Create;
import com.prdmanage.module.document.DocumentTypes.Item;
import com.prdmanage.module.document.DocumentTypes.VersionItem;
import com.prdmanage.module.document.DocumentTypes.WriteResult;
import com.prdmanage.module.file.PrivateFileResponses;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import org.springframework.core.io.InputStreamResource;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/documents")
class DocumentController {

    private final DocumentReads reads;
    private final DocumentWrites writes;
    private final DocumentCommands commands;
    private final DocumentBatches batches;
    private final PrivateFileResponses files;

    DocumentController(DocumentReads reads, DocumentWrites writes, DocumentCommands commands, DocumentBatches batches,
                       PrivateFileResponses files) {
        this.reads = reads;
        this.writes = writes;
        this.commands = commands;
        this.batches = batches;
        this.files = files;
    }

    @GetMapping
    Result<PageResult<Item>> list(@AuthenticationPrincipal CurrentUser actor,
            @RequestParam(required = false) @Size(max = 200) String q,
            @RequestParam(required = false) @Positive Long categoryItemId,
            @RequestParam(required = false) String objectType, @RequestParam(required = false) TargetType targetType,
            @RequestParam(required = false) @Positive Long targetId,
            @RequestParam(defaultValue = "1") int pageNum, @RequestParam(defaultValue = "10") int pageSize) {
        return Result.ok(reads.list(actor, new Filter(q, categoryItemId, objectType, targetType, targetId),
                new CollaborationPage(pageNum, pageSize)));
    }

    @PostMapping
    Result<WriteResult> create(@AuthenticationPrincipal CurrentUser actor, @Valid @RequestBody Create input) {
        return Result.ok(writes.create(actor, commands.validate(input)));
    }

    @PostMapping(path = "/batch", consumes = MediaType.APPLICATION_JSON_VALUE)
    Result<BatchResult> batch(@AuthenticationPrincipal CurrentUser actor, HttpServletRequest request) {
        return Result.ok(batches.write(actor, request));
    }

    @GetMapping("/{id}/versions")
    Result<PageResult<VersionItem>> versions(@AuthenticationPrincipal CurrentUser actor, @PathVariable @Positive long id,
            @RequestParam(defaultValue = "1") int pageNum, @RequestParam(defaultValue = "10") int pageSize) {
        return Result.ok(reads.versions(actor, id, new CollaborationPage(pageNum, pageSize)));
    }

    @PostMapping("/{id}/versions")
    Result<WriteResult> append(@AuthenticationPrincipal CurrentUser actor, @PathVariable @Positive long id,
                               @Valid @RequestBody Append input) {
        return Result.ok(writes.append(actor, id, commands.validate(input)));
    }

    @GetMapping("/{id}/versions/{versionId}/preview")
    ResponseEntity<byte[]> preview(@AuthenticationPrincipal CurrentUser actor, @PathVariable @Positive long id,
                                   @PathVariable @Positive long versionId) {
        return files.preview(actor, reads.versionFile(actor, id, versionId));
    }

    @GetMapping("/{id}/versions/{versionId}/download")
    ResponseEntity<InputStreamResource> download(@AuthenticationPrincipal CurrentUser actor,
            @PathVariable @Positive long id, @PathVariable @Positive long versionId) {
        return files.download(actor, reads.versionFile(actor, id, versionId));
    }
}
