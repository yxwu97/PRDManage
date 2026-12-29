package com.prdmanage.module.rd;

import static com.prdmanage.module.access.TargetType.RD_TASK;

import com.prdmanage.common.BusinessClock;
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
    private final BusinessClock clock;

    RdProjectExportAdapter(RdProjectMapper projects, ObjectAccessService access, BusinessClock clock) {
        this.projects = projects;
        this.access = access;
        this.clock = clock;
    }

    @Override
    public ExportResource resource() {
        return ExportResource.RD_PROJECTS;
    }

    @Override
    public ExportRows fetch(CurrentUser actor, ExportRequest request, long offset, int limit) {
        var query = RdProjectFilter.fromExport(request.filters()).query(actor, access);
        String sort = RdProjectFilter.order(RdQueries.exportSort(request.sort()));
        List<List<?>> rows = projects.list(query, sort, offset, limit, access.scope(actor, RD_TASK, "t"),
                        clock.businessDate(), false).stream()
                .<List<?>>map(row -> Arrays.asList(row.projectNo(), row.name(), row.projectType().name(),
                        row.developmentType().name(), row.managerName(), row.projectSize().name(), row.taskCount(),
                        row.completedCount(), row.uncompletedCount(), row.overdueCount(), row.status().name(),
                        row.startDate(), row.plannedEndDate(), row.actualEndDate(), row.updateTime()))
                .toList();
        return new ExportRows(List.of("项目编号", "项目名称", "项目类型", "需求类型", "项目负责人", "项目规模",
                "任务数量", "完成情况", "未完成数量", "逾期数量", "状态", "实际开始日", "计划完成日", "实际完成日",
                "更新时间"), rows);
    }
}
