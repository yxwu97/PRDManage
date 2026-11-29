package com.prdmanage.module.issue;

import com.prdmanage.common.CurrentUser;
import com.prdmanage.module.access.ObjectAccessService;
import com.prdmanage.module.export.ExportAdapter;
import com.prdmanage.module.export.ExportRequest;
import com.prdmanage.module.export.ExportResource;
import java.util.Arrays;
import java.util.List;
import org.springframework.stereotype.Component;

@Component
class IssueExportAdapter implements ExportAdapter {
    private final IssueMapper issues;
    private final ObjectAccessService access;

    IssueExportAdapter(IssueMapper issues, ObjectAccessService access) {
        this.issues = issues;
        this.access = access;
    }

    @Override
    public ExportResource resource() {
        return ExportResource.ISSUES;
    }

    @Override
    public ExportRows fetch(CurrentUser actor, ExportRequest request, long offset, int limit) {
        var query = IssueFilter.fromExport(request.filters()).query(actor, access);
        var rows = issues.list(actor, query, IssueFilter.exportSort(request.sort()), offset, limit).stream()
                .<List<?>>map(row -> Arrays.asList(row.issueNo(), row.title(), row.type().name(), row.status().name(),
                        row.priorityLabel(), row.importanceLabel(), row.urgencyLabel(), row.moduleLabel(),
                        row.rdProjectNo(), row.rdProjectName(), row.proposerName(), row.ownerNames(),
                        row.proposedOn(), row.updateTime(), row.integrationProjectName(), row.productName(),
                        row.deviceModelName(), row.softwareProductName())).toList();
        return new ExportRows(List.of("工单编号", "标题", "类型", "状态", "优先级", "重要程度", "紧急程度", "产品模块",
                "研发项目编号", "研发项目", "提出人", "责任人", "提出日", "更新时间",
                "集成项目", "硬件产品", "设备型号", "软件产品"), rows);
    }
}
