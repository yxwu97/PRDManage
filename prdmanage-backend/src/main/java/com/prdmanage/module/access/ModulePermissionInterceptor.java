package com.prdmanage.module.access;

import com.prdmanage.common.ApiException;
import com.prdmanage.common.CurrentUser;
import com.prdmanage.module.system.permission.PermissionService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.HandlerMapping;

@Component
public class ModulePermissionInterceptor implements HandlerInterceptor {
    private static final Map<String, String> MODULES = Map.ofEntries(
            Map.entry("issues", "ISSUE"), Map.entry("presales-supports", "PRESALES_SUPPORT"),
            Map.entry("tasks", "RD_TASK"), Map.entry("task-packages", "RD_TASK"),
            Map.entry("rd-projects", "RD_PROJECT"),
            Map.entry("integration-projects", "INTEGRATION_PROJECT"),
            Map.entry("integration-tasks", "INTEGRATION_TASK"), Map.entry("products", "PRODUCT"),
            Map.entry("software-products", "PRODUCT"), Map.entry("device-models", "DEVICE_MODEL"),
            Map.entry("documents", "DOCUMENT"), Map.entry("comment-center", "COMMENT"),
            Map.entry("analytics", "ANALYTICS"), Map.entry("performance", "PERFORMANCE"),
            Map.entry("cockpit", "COCKPIT"));
    private final PermissionService permissions;

    ModulePermissionInterceptor(PermissionService permissions) {
        this.permissions = permissions;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        Object value = request.getAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE);
        if (value == null) return true;
        String route = value.toString();
        String module = module(route);
        if (module == null) return true;
        String action = action(route, request.getMethod());
        if (action == null) return true;
        var auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.getPrincipal() instanceof CurrentUser actor
                && permissions.hasAction(actor, module, action)) return true;
        throw new ApiException(HttpStatus.FORBIDDEN, "OPERATION_FORBIDDEN", "无操作权限");
    }

    private static String module(String route) {
        if (!route.startsWith("/api/") || route.endsWith("/exports")) return null;
        // Workbench panels enforce the corresponding business module permissions in their services.
        if (route.contains("/comments")) return "COMMENT";
        if (route.matches("/api/rd-projects/[^/]+/tasks(?:/.*)?")) return "RD_TASK";
        if (route.matches("/api/rd-projects/[^/]+/gantt")) return "RD_TASK";
        if (route.matches("/api/integration-projects/[^/]+/tasks(?:/.*)?")) return "INTEGRATION_TASK";
        return MODULES.get(route.substring(5).split("/", 2)[0]);
    }

    private static String action(String route, String method) {
        if ("POST".equals(method) && "/api/tasks/batch-delete".equals(route)) return "DELETE";
        return switch (method) {
            case "GET", "HEAD" -> "VIEW";
            case "DELETE" -> "DELETE";
            case "PUT", "PATCH" -> "EDIT";
            case "POST" -> isUpdate(route) ? "EDIT" : "CREATE";
            default -> null;
        };
    }

    private static boolean isUpdate(String route) {
        return route.endsWith("/transitions") || route.endsWith("/batch-status") || route.endsWith("/historical-status")
                || route.endsWith("/merge") || route.endsWith("/acceptance") || route.endsWith("/acknowledge")
                || route.endsWith("/publish") || route.matches("/api/documents/[^/]+/versions");
    }
}
