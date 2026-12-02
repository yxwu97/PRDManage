package com.prdmanage.module.system.permission;

import com.fasterxml.jackson.databind.JsonNode;
import com.prdmanage.common.ApiException;
import com.prdmanage.common.CurrentUser;
import com.prdmanage.module.export.ExportAdapter;
import com.prdmanage.module.export.ExportRequest;
import com.prdmanage.module.export.ExportResource;
import com.prdmanage.module.system.SystemChecks;
import com.prdmanage.module.system.role.RoleService;
import java.util.Arrays;
import java.util.List;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpStatus;

@Configuration
class RoleExportAdapters {

    @Bean
    ExportAdapter rolesExport(RoleService service) {
        return new ExportAdapter() {
            @Override
            public ExportResource resource() {
                return ExportResource.ROLES;
            }

            @Override
            public ExportRows fetch(CurrentUser actor, ExportRequest request, long offset, int limit) {
                requireAdmin(actor);
                var filters = request.filters();
                var rows = service.export(text(filters, "q"), text(filters, "roleSource"), text(filters, "status"),
                                offset, limit).stream()
                        .<List<?>>map(row -> Arrays.asList(row.name(), row.roleCode(),
                                row.builtin() ? "系统预置" : "自定义", row.directUserCount(), row.departmentCount(),
                                "ACTIVE".equals(row.status()) ? "启用" : "停用", row.description())).toList();
                return new ExportRows(List.of("角色名称", "角色编号", "来源", "直接用户", "分配部门", "状态", "说明"), rows);
            }
        };
    }

    @Bean
    ExportAdapter rolePermissionsExport(PermissionService service) {
        return new ExportAdapter() {
            @Override
            public ExportResource resource() {
                return ExportResource.ROLE_PERMISSIONS;
            }

            @Override
            public ExportRows fetch(CurrentUser actor, ExportRequest request, long offset, int limit) {
                requireAdmin(actor);
                var filters = request.filters();
                var rows = service.export(id(filters, "roleId"), text(filters, "moduleCode"), offset, limit).stream()
                        .<List<?>>map(row -> List.of(row.roleName(), row.moduleLabel(), granted(row.menuVisible()),
                                granted(row.actions().contains("VIEW")), granted(row.actions().contains("CREATE")),
                                granted(row.actions().contains("EDIT")), granted(row.actions().contains("DELETE")),
                                granted(row.actions().contains("EXPORT")), scopeLabel(row.scopeCode()))).toList();
                return new ExportRows(List.of("角色", "业务模块", "菜单可见", "查看", "新建", "编辑", "删除", "导出", "数据范围"),
                        rows);
            }
        };
    }

    private static String scopeLabel(String scope) {
        return switch (scope) {
            case PermissionCatalog.ALL -> "全部";
            case PermissionCatalog.DEPT_AND_SUB -> "本部门及下级";
            case PermissionCatalog.DEPT_ONLY -> "本部门";
            case PermissionCatalog.PARTICIPATED -> "本人参与";
            case PermissionCatalog.SELF -> "仅本人";
            default -> "不适用";
        };
    }

    private static String granted(boolean value) {
        return value ? "✓" : "—";
    }

    private static void requireAdmin(CurrentUser actor) {
        if (!actor.systemAdmin()) throw new ApiException(HttpStatus.FORBIDDEN, "OPERATION_FORBIDDEN", "无操作权限");
    }

    private static String text(JsonNode node, String key) {
        var value = node == null ? null : node.get(key);
        if (value == null || value.isNull()) return null;
        if (!value.isTextual()) throw SystemChecks.field(key, "请提供文本筛选值");
        return SystemChecks.text(value.asText());
    }

    private static Long id(JsonNode node, String key) {
        String value = text(node, key);
        if (value == null) return null;
        try {
            if (value.matches("[1-9][0-9]{0,18}")) return Long.parseLong(value);
        } catch (NumberFormatException ignored) {
        }
        throw SystemChecks.field(key, "请提供有效的十进制 ID");
    }
}
