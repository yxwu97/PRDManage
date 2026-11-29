package com.prdmanage.module.catalog;

import com.prdmanage.common.ApiException;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.springframework.http.HttpStatus;

final class CatalogChecks {

    private CatalogChecks() {}

    static ApiException missing() {
        return new ApiException(HttpStatus.NOT_FOUND, "RESOURCE_NOT_FOUND", "产品台账记录不可访问");
    }

    static ApiException field(String name, String message) {
        return new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "VALIDATION_FAILED", message, Map.of("fieldErrors", Map.of(name, message)), null);
    }

    static void version(Long input, long current) {
        if (!Objects.equals(input, current)) {
            throw new ApiException(HttpStatus.CONFLICT, "VERSION_CONFLICT", "记录已变更，请重新读取");
        }
    }

    static String optional(String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }

    static void dates(LocalDate released, LocalDate discontinued) {
        if (released != null && discontinued != null && discontinued.isBefore(released)) {
            throw field("discontinuedOn", "停产日期不可早于发布日期");
        }
    }

    static long offset(int pageNum, int pageSize) {
        if (pageNum < 1) throw field("pageNum", "页码必须大于零");
        if (!List.of(10, 20, 50, 100).contains(pageSize)) throw field("pageSize", "不支持该分页大小");
        return (pageNum - 1L) * pageSize;
    }
}
