package com.prdmanage.module.rd;

import com.prdmanage.common.BusinessClock;
import com.prdmanage.common.CurrentUser;
import com.prdmanage.module.access.ObjectAccessService;
import com.prdmanage.module.export.ExportAdapter;
import com.prdmanage.module.export.ExportRequest;
import com.prdmanage.module.export.ExportResource;
import java.util.Arrays;
import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
class RdTaskExportAdapter implements ExportAdapter {
    private final RdTaskMapper tasks;
    private final ObjectAccessService access;
    private final BusinessClock clock;
    private final int superOverdueDays;

    RdTaskExportAdapter(RdTaskMapper tasks, ObjectAccessService access, BusinessClock clock,
                        @Value("${prdmanage.cockpit.issue-super-overdue-days}") int superOverdueDays) {
        this.tasks = tasks;
        this.access = access;
        this.clock = clock;
        this.superOverdueDays = superOverdueDays;
    }

    @Override
    public ExportResource resource() {
        return ExportResource.TASKS;
    }

    @Override
    public ExportRows fetch(CurrentUser actor, ExportRequest request, long offset, int limit) {
        var businessDate = clock.businessDate();
        var query = RdTaskFilter.fromExport(request.filters()).query(actor, access, businessDate, superOverdueDays);
        String sort = RdTaskFilter.order(RdQueries.exportSort(request.sort()));
        List<List<?>> rows = tasks.list(query, sort, offset, limit, businessDate).stream()
                .<List<?>>map(row -> Arrays.asList(row.taskNo(), row.name(), row.projectNo(), row.projectName(),
                        row.packageName(), row.status().name(), row.priorityLabel(), row.ownerNames(),
                        row.plannedStartDate(), row.plannedEndDate(), row.actualStartDate(), row.actualEndDate(),
                        row.updateTime())).toList();
        return new ExportRows(List.of("任务编号", "任务名称", "项目编号", "项目名称", "任务包", "状态", "优先级", "负责人",
                "计划开始日", "计划完成日", "实际开始日", "实际完成日", "更新时间"), rows);
    }
}
