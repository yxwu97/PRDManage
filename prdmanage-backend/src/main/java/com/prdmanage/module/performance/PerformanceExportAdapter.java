package com.prdmanage.module.performance;

import com.fasterxml.jackson.databind.JsonNode;
import com.prdmanage.common.CurrentUser;
import com.prdmanage.module.export.ExportAdapter;
import com.prdmanage.module.export.ExportRequest;
import com.prdmanage.module.export.ExportResource;
import com.prdmanage.module.system.SystemChecks;
import java.util.List;
import org.springframework.stereotype.Component;

@Component
class PerformanceExportAdapter implements ExportAdapter {

    private static final List<String> HEADERS = List.of("人员", "登录账号", "所属部门", "当月申请数量", "延续数量",
            "总任务数量", "当月完成数量", "逾期完成数量", "当月未完成数量", "考核得分");
    private final PerformanceService service;

    PerformanceExportAdapter(PerformanceService service) {
        this.service = service;
    }

    @Override
    public ExportResource resource() {
        return ExportResource.PERFORMANCE;
    }

    @Override
    public ExportRows fetch(CurrentUser actor, ExportRequest request, long offset, int limit) {
        var query = request.filters();
        String month = text(query, "month", 7);
        String search = text(query, "q", 120);
        boolean includeInactive = includeInactive(query);
        var rows = service.export(actor, month, search, includeInactive, offset, limit).stream()
                .map(PerformanceExportAdapter::cells).toList();
        return new ExportRows(HEADERS, rows);
    }

    private static List<?> cells(PerformanceTypes.Row row) {
        var person = row.person();
        return List.of(person.displayName(), person.userNo(), person.departmentName(), row.appliedCount(),
                row.carriedOverCount(), row.totalCount(), row.completedCount(), row.overdueCompletedCount(),
                row.incompleteCount(), row.score());
    }

    private static String text(JsonNode query, String name, int maxLength) {
        var value = query == null ? null : query.get(name);
        if (value == null || value.isNull()) return null;
        if (!value.isTextual() || value.asText().length() > maxLength) {
            throw SystemChecks.field(name, "导出筛选参数无效");
        }
        return value.asText();
    }

    private static boolean includeInactive(JsonNode query) {
        var value = query == null ? null : query.get("includeInactive");
        if (value == null || value.isNull()) return false;
        if (!value.isBoolean()) throw SystemChecks.field("includeInactive", "导出筛选参数无效");
        return value.asBoolean();
    }
}
