package com.prdmanage.module.export;

import com.fasterxml.jackson.databind.JsonNode;
import jakarta.validation.constraints.NotNull;

public record ExportRequest(JsonNode filters, JsonNode sort, @NotNull Scope scope, @NotNull Format format,
                            Integer pageNum, Integer pageSize) {

    public enum Scope {
        FILTERED_ALL, CURRENT_PAGE
    }

    public enum Format {
        XLSX, CSV
    }
}
