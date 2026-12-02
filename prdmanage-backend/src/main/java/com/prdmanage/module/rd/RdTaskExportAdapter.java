package com.prdmanage.module.rd;

import static com.prdmanage.module.access.TargetType.RD_TASK;
import static com.prdmanage.module.access.TargetType.RD_PROJECT;

import com.prdmanage.common.BusinessClock;
import com.prdmanage.common.CurrentUser;
import com.prdmanage.module.access.ObjectAccessService;
import com.prdmanage.module.access.ObjectKey;
import com.prdmanage.module.export.ExportAdapter;
import com.prdmanage.module.export.ExportRequest;
import com.prdmanage.module.export.ExportResource;
import com.prdmanage.module.rd.RdTypes.OwnerRef;
import com.prdmanage.module.rd.RdTypes.Task;
import com.prdmanage.module.rd.RdTypes.TaskStatus;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Collectors;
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
        var filter = RdTaskFilter.fromExport(request.filters());
        if (filter.projectId() != null) {
            access.requireReadable(actor, new ObjectKey(RD_PROJECT, filter.projectId()));
        }
        var query = filter.query(actor, access, businessDate, superOverdueDays);
        String sort = RdTaskFilter.order(RdQueries.exportSort(request.sort()), false);
        var result = tasks.enrich(tasks.list(query, sort, offset, limit, businessDate),
                access.scope(actor, RD_TASK, "predecessor"));
        return new ExportRows(List.of("顺序号", "任务编号", "任务名称", "前置任务", "项目编号", "项目名称", "任务包",
                "状态", "优先级", "责任人", "协助人", "检查人",
                "计划开始日", "计划完成日", "实际开始日", "实际完成日", "更新时间"),
                result.stream().map(RdTaskExportAdapter::exportRow).toList());
    }

    private static List<?> exportRow(Task row) {
        String predecessorNames = row.predecessors().stream().map(ref -> "#" + ref.sortOrder() + " " + ref.name())
                .collect(Collectors.joining("、"));
        return Arrays.asList(row.sortOrder(), row.taskNo(), row.name(), predecessorNames, row.projectNo(),
                row.projectName(), row.packageName(), status(row.status()), row.priorityLabel(), row.ownerNames(),
                names(row.assistants()), names(row.reviewers()), row.plannedStartDate(), row.plannedEndDate(),
                row.actualStartDate(), row.actualEndDate(), row.updateTime());
    }

    private static String names(List<OwnerRef> people) {
        return people.stream().map(OwnerRef::displayName).collect(Collectors.joining("、"));
    }

    private static String status(TaskStatus status) {
        return switch (status) {
            case NOT_STARTED -> "待启动";
            case IN_PROGRESS -> "研发中";
            case ON_HOLD -> "已暂停";
            case COMPLETED -> "已完成";
            case CANCELLED -> "已取消";
        };
    }
}
