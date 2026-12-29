package com.prdmanage.module.export;

import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.prdmanage.common.ApiException;
import com.prdmanage.common.CurrentUser;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody;

@RestController
class OperationsExportController {
    private final ExportController exports;

    OperationsExportController(ExportController exports) {
        this.exports = exports;
    }

    @PostMapping("/api/technical-support/operations/exports")
    ResponseEntity<StreamingResponseBody> export(@AuthenticationPrincipal CurrentUser actor,
                                                  @Valid @RequestBody ExportRequest request) {
        ObjectNode filters = JsonNodeFactory.instance.objectNode();
        if (request.filters() != null && !request.filters().isNull()) {
            if (!(request.filters() instanceof ObjectNode input)) {
                throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "VALIDATION_FAILED", "请检查导出筛选条件");
            }
            filters.setAll(input);
        }
        filters.put("operationsOnly", true);
        return exports.export(actor, "issues", new ExportRequest(filters, request.sort(), request.scope(),
                request.format(), request.pageNum(), request.pageSize()));
    }
}
