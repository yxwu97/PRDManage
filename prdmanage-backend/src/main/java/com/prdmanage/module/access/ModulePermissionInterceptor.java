package com.prdmanage.module.access;

import com.prdmanage.common.ApiException;
import com.prdmanage.common.CurrentUser;
import com.prdmanage.module.system.permission.PermissionService;
import jakarta.servlet.DispatcherType;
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
    private static final String OPERATIONS_EXPORT = "/api/technical-support/operations/exports";
    private static final String EXPORT_AUTHORIZED = ModulePermissionInterceptor.class.getName() + ".exportAuthorized";
    private static final String GANTT_OUTPUT = "/api/rd-projects/{projectId}/gantt/output-audit";
    private static final Map<String, String> MODULES = Map.ofEntries(
            Map.entry("issues", "ISSUE"), Map.entry("presales-supports", "PRESALES_SUPPORT"),
            Map.entry("tasks", "RD_TASK"), Map.entry("task-packages", "RD_TASK"),
            Map.entry("rd-projects", "RD_PROJECT"),
            Map.entry("integration-projects", "INTEGRATION_PROJECT"),
            Map.entry("integration-tasks", "INTEGRATION_TASK"), Map.entry("products", "PRODUCT"),
            Map.entry("software-products", "PRODUCT"), Map.entry("device-models", "DEVICE_MODEL"),
            Map.entry("documents", "DOCUMENT"), Map.entry("comment-center", "COMMENT"),
            Map.entry("analytics", "ANALYTICS"), Map.entry("performance", "PERFORMANCE"),
            Map.entry("performance-adjustments", "PERFORMANCE_ADJUSTMENT"),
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
        // Review endpoints authorize individual fields and personnel in ReviewAccessPolicy.
        if (route.equals("/api/performance/review-roles") || route.equals("/api/performance/review-roles/members")
                || route.equals("/api/performance/review-roles/changes")) {
            response.setHeader("Cache-Control","private, no-store");
            var identity = SecurityContextHolder.getContext().getAuthentication();
            if (identity != null && identity.getPrincipal() instanceof CurrentUser admin && admin.systemAdmin()) return true;
            throw new ApiException(HttpStatus.FORBIDDEN, "OPERATION_FORBIDDEN", "无角色管理权限");
        }
        // Only these exact mapped operations delegate to the monthly duty policy.
        if (usesAdjustmentPolicy(route,request.getMethod())) return true;
        boolean operations = route.equals("/api/technical-support/operations")
                || route.startsWith("/api/technical-support/operations/");
        String module = operations ? "ISSUE" : module(route);
        if (module == null) return true;
        // StreamingResponseBody resumes the same request after the authentication filter has exited.
        boolean export = OPERATIONS_EXPORT.equals(route);
        if (export && request.getDispatcherType() == DispatcherType.ASYNC
                && Boolean.TRUE.equals(request.getAttribute(EXPORT_AUTHORIZED))) return true;
        boolean update = handler instanceof org.springframework.web.method.HandlerMethod endpoint
                && endpoint.hasMethodAnnotation(UpdateAction.class);
        String action = export ? "EXPORT" : action(route, request.getMethod(), update);
        if (action == null) return true;
        var auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.getPrincipal() instanceof CurrentUser actor
                && (!operations || (permissions.hasAction(actor, "PRESALES_SUPPORT", "VIEW")
                    && permissions.hasAction(actor, "ISSUE", "VIEW")))
                && permissions.hasAction(actor, module, action)) {
            if (export) request.setAttribute(EXPORT_AUTHORIZED, Boolean.TRUE);
            return true;
        }
        throw new ApiException(HttpStatus.FORBIDDEN, "OPERATION_FORBIDDEN", "无操作权限");
    }

    private static boolean usesAdjustmentPolicy(String route,String method) {
        String base="/api/performance/reviews/{month}";
        String list=base+"/adjustments";
        if ("POST".equals(method)) return route.equals(list+"/changes");
        return "GET".equals(method) && java.util.Set.of("/api/performance-adjustments/context",
                base+"/refresh-status",list,list+"/people",list+"/detail",list+"/history",
                list+"/editor-context").contains(route);
    }

    private static String module(String route) {
        if (!route.startsWith("/api/") || route.endsWith("/exports")) return null;
        // Workbench panels enforce the corresponding business module permissions in their services.
        if (route.contains("/comments")) return "COMMENT";
        if (route.matches("/api/rd-projects/[^/]+/tasks(?:/.*)?")) return "RD_TASK";
        if (route.equals(GANTT_OUTPUT) || route.matches("/api/rd-projects/[^/]+/gantt")) return "RD_TASK";
        if (route.matches("/api/integration-projects/[^/]+/tasks(?:/.*)?")) return "INTEGRATION_TASK";
        return MODULES.get(route.substring(5).split("/", 2)[0]);
    }

    private static String action(String route, String method, boolean update) {
        if (route.equals("/api/performance/reviews") || route.startsWith("/api/performance/reviews/")) return "VIEW";
        if ("POST".equals(method) && "/api/tasks/batch-delete".equals(route)) return "DELETE";
        if ("POST".equals(method) && GANTT_OUTPUT.equals(route)) return "VIEW";
        return switch (method) {
            case "GET", "HEAD" -> "VIEW";
            case "DELETE" -> "DELETE";
            case "PATCH" -> "EDIT";
            case "POST" -> update || isUpdate(route) ? "EDIT" : "CREATE";
            default -> null;
        };
    }

    private static boolean isUpdate(String route) {
        return route.endsWith("/transitions") || route.endsWith("/batch-status") || route.endsWith("/historical-status")
                || route.endsWith("/historical-dates")
                || route.endsWith("/merge") || route.endsWith("/acceptance") || route.endsWith("/acknowledge")
                || route.endsWith("/publish") || route.matches("/api/documents/[^/]+/versions");
    }
}
