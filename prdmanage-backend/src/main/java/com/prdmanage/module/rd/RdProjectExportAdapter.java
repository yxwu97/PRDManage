package com.prdmanage.module.rd;

import com.prdmanage.common.CurrentUser;
import com.prdmanage.module.access.ObjectAccessService;
import com.prdmanage.module.export.ExportAdapter;
import com.prdmanage.module.export.ExportRequest;
import com.prdmanage.module.export.ExportResource;
import java.util.Arrays;
import java.util.List;
import org.springframework.stereotype.Component;

@Component
class RdProjectExportAdapter implements ExportAdapter {
    private final RdProjectMapper projects;
    private final ObjectAccessService access;

    RdProjectExportAdapter(RdProjectMapper projects, ObjectAccessService access) {
        this.projects = projects;
        this.access = access;
    }

    @Override
    public ExportResource resource() {
        return ExportResource.RD_PROJECTS;
    }

    @Override
    public ExportRows fetch(CurrentUser actor, ExportRequest request, long offset, int limit) {
        var query = RdProjectFilter.fromExport(request.filters()).query(actor, access);
        String sort = RdProjectFilter.order(RdQueries.exportSort(request.sort()));
        List<List<?>> rows = projects.list(query, sort, offset, limit).stream()
                .<List<?>>map(row -> Arrays.asList(row.projectNo(), row.name(), row.projectType().name(),
                        row.developmentType().name(), row.projectSize().name(), row.status().name(),
                        row.managerName(), row.startDate(), row.plannedEndDate(), row.actualEndDate(), row.updateTime()))
                .toList();
        return new ExportRows(List.of("项目编号", "项目名称", "项目类型", "研发类型", "项目规模", "状态",
                "负责人", "实际开始日", "计划完成日", "实际完成日", "更新时间"), rows);
    }
}
