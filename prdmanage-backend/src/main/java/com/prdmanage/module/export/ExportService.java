package com.prdmanage.module.export;

import com.prdmanage.common.ApiException;
import com.prdmanage.common.CurrentUser;
import com.prdmanage.module.system.permission.PermissionService;
import java.util.List;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class ExportService {

    private static final List<Integer> PAGE_SIZES = List.of(10, 20, 50, 100);
    private final ObjectProvider<ExportAdapter> adapters;
    private final int maxRows;
    private final PermissionService permissions;

    ExportService(ObjectProvider<ExportAdapter> adapters, PermissionService permissions, @Value("${prdmanage.exports.max-rows:10000}") int maxRows) {
        if (maxRows < 1 || maxRows >= 1_048_576) {
            throw new IllegalArgumentException("导出行数上限须在 1 到 1048575 之间");
        }
        this.adapters = adapters;
        this.permissions = permissions;
        this.maxRows = maxRows;
    }

    @Transactional(readOnly = true)
    public ExportAdapter.ExportRows collect(CurrentUser actor, ExportResource resource, ExportRequest request) {
        if (actor == null) {
            throw new ApiException(HttpStatus.UNAUTHORIZED, "UNAUTHENTICATED", "请先登录");
        }
        ExportAdapter adapter = adapters.stream().filter(candidate -> candidate.resource() == resource).findFirst()
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "RESOURCE_NOT_FOUND", "导出功能未开放"));
        requireExport(actor, resource);
        var window = window(request);
        var result = adapter.fetch(actor, request, window.offset(), window.limit());
        if (result.rows().size() > maxRows) {
            throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "EXPORT_LIMIT_EXCEEDED", "请缩小筛选范围后重新导出");
        }
        return result;
    }

    private void requireExport(CurrentUser actor, ExportResource resource) {
        if (actor.systemAdmin()) return;
        String module = switch (resource) {
            case RD_PROJECTS -> "RD_PROJECT";
            case TASKS -> "RD_TASK";
            case ISSUES -> "ISSUE";
            case PRESALES_SUPPORTS -> "PRESALES_SUPPORT";
            case INTEGRATION_PROJECTS -> "INTEGRATION_PROJECT";
            case PRODUCTS -> "PRODUCT";
            case DEVICE_MODELS -> "DEVICE_MODEL";
            case PERFORMANCE -> "PERFORMANCE";
            case ROLES, ROLE_PERMISSIONS -> null;
        };
        if (module == null || !permissions.hasAction(actor, module, "EXPORT")) {
            throw new ApiException(HttpStatus.FORBIDDEN, "OPERATION_FORBIDDEN", "无操作权限");
        }
    }

    private Window window(ExportRequest request) {
        if (request.filters() != null && !request.filters().isObject()) {
            throw invalidRequest();
        }
        if (request.scope() == ExportRequest.Scope.FILTERED_ALL) {
            return new Window(0, maxRows + 1);
        }
        if (request.pageNum() == null || request.pageNum() < 1 || request.pageSize() == null
                || !PAGE_SIZES.contains(request.pageSize())) {
            throw invalidRequest();
        }
        long offset = (request.pageNum() - 1L) * request.pageSize();
        return new Window(offset, Math.min(request.pageSize(), maxRows + 1));
    }

    private static ApiException invalidRequest() {
        return new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "VALIDATION_FAILED", "请检查导出筛选和页码");
    }

    private record Window(long offset, int limit) {
    }
}
