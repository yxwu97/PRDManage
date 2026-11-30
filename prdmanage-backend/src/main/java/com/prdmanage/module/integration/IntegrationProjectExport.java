package com.prdmanage.module.integration;

import static com.prdmanage.module.integration.IntegrationTypes.*;

import com.prdmanage.common.CurrentUser;
import com.prdmanage.module.access.ObjectAccessService;
import com.prdmanage.module.export.ExportAdapter;
import com.prdmanage.module.export.ExportRequest;
import com.prdmanage.module.export.ExportResource;
import java.util.Arrays;
import java.util.List;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
class IntegrationProjectExport implements ExportAdapter {
    private final IntegrationProjectMapper projects;
    private final ObjectAccessService access;

    IntegrationProjectExport(IntegrationProjectMapper projects, ObjectAccessService access) {
        this.projects = projects;
        this.access = access;
    }

    @Override
    public ExportResource resource() {
        return ExportResource.INTEGRATION_PROJECTS;
    }

    @Override
    @Transactional(readOnly = true)
    public ExportRows fetch(CurrentUser actor, ExportRequest request, long offset, int limit) {
        var input = request.filters();
        var filters = new ProjectFilter(IntegrationQuery.text(input, "q"),
                IntegrationQuery.enumValue(input, "status", ProjectStatus.class),
                IntegrationQuery.enumValue(input, "projectType", ProjectType.class),
                IntegrationQuery.text(input, "partnerName"), IntegrationQuery.text(input, "province"),
                IntegrationQuery.text(input, "city"), IntegrationQuery.enumValue(input, "archive", Archive.class));
        var rows = projects.list(projects.selection(actor, access, filters), IntegrationQuery.exportSort(request.sort()),
                offset, limit).stream().<List<?>>map(row -> Arrays.asList(row.projectNo(), row.name(), row.oaCustomerNames(),
                row.customerTypeLabel(), row.projectType(), row.partnerName(), row.province(), row.city(),
                row.status(), row.acceptedOn(), row.managerName()))
                .toList();
        return new ExportRows(List.of("项目编号", "项目名称", "OA关联客户名称", "客户类型", "项目类型", "合作商",
                "省份", "城市", "状态", "验收日期", "负责人"), rows);
    }
}
