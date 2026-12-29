package com.prdmanage.module.presales;

import com.prdmanage.common.BusinessClock;
import com.prdmanage.common.CurrentUser;
import com.prdmanage.module.access.ObjectAccessService;
import com.prdmanage.module.export.ExportAdapter;
import com.prdmanage.module.export.ExportRequest;
import com.prdmanage.module.export.ExportResource;
import com.prdmanage.module.issue.IssueChecks;
import java.util.Arrays;
import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
class PresalesExportAdapter implements ExportAdapter {
    private final PresalesMapper supports;
    private final ObjectAccessService access;
    private final BusinessClock clock;
    private final int superOverdueDays;

    PresalesExportAdapter(PresalesMapper supports, ObjectAccessService access, BusinessClock clock,
                          @Value("${prdmanage.cockpit.issue-super-overdue-days}") int superOverdueDays) {
        this.supports = supports;
        this.access = access;
        this.clock = clock;
        this.superOverdueDays = superOverdueDays;
    }

    @Override
    public ExportResource resource() {
        return ExportResource.PRESALES_SUPPORTS;
    }

    @Override
    public ExportRows fetch(CurrentUser actor, ExportRequest request, long offset, int limit) {
        var filter = PresalesFilter.fromExport(request.filters());
        var query = filter.query(actor, access, clock.businessDate(), superOverdueDays);
        var order = PresalesFilter.order(IssueChecks.text(request.sort(), null, "sort"));
        var rows = supports.list(actor, query, order, offset, limit).stream()
                .<List<?>>map(row -> Arrays.asList(row.supportNo(), row.title(), row.status().name(),
                        row.importanceLabel(), row.urgencyLabel(), row.rdProjectNo(), row.rdProjectName(),
                        row.integrationProjectName(), row.productName(), row.deviceModelName(), row.softwareProductName(),
                        row.proposerName(), row.ownerNames(), row.proposedOn(), row.expectedCompletionDate(), row.requiredCompletionDate(),
                        row.actualCompletionDate(), row.updateTime())).toList();
        String name = switch (filter.workflow()) {
            case COM04 -> "工作任务";
            case SER01 -> "售前支持";
            case BSAL05 -> "施工申请";
            case SER02 -> "售后支持";
        };
        return new ExportRows(List.of(name + "编号", name + "名称", "处理状态", "重要程度", "紧急程度",
                "研发项目编号", "研发项目", "集成项目", "硬件产品", "设备型号", "软件产品", "提出人",
                "责任人", "提出日期", "预计完成日期", "要求完成日期", "实际完成日期", "更新时间"), rows);
    }
}
