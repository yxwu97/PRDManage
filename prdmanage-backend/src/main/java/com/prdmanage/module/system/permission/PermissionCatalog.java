package com.prdmanage.module.system.permission;

import com.prdmanage.module.system.SystemChecks;
import java.util.List;

public final class PermissionCatalog {

    public static final List<String> REVIEW_WRITES = List.of("CALCULATE","EVENT","RATING","FEEDBACK","SELF_CONFIRMATION","APPROVAL","FREEZE");
    public static final String ALL = "ALL";
    public static final String DEPT_AND_SUB = "DEPT_AND_SUB";
    public static final String DEPT_ONLY = "DEPT_ONLY";
    public static final String PARTICIPATED = "PARTICIPATED";
    public static final String SELF = "SELF";
    public static final String NOT_APPLICABLE = "NOT_APPLICABLE";
    private static final List<String> SCOPES_BY_WIDTH = List.of(ALL, DEPT_AND_SUB, DEPT_ONLY, PARTICIPATED, SELF);
    private static final List<String> OWNERSHIP_SCOPES = List.of(ALL, DEPT_AND_SUB, DEPT_ONLY, SELF);
    private static final List<String> NO_SCOPE = List.of(NOT_APPLICABLE);

    private static final List<String> VIEW = List.of("VIEW");
    private static final List<String> WORK = List.of("VIEW", "CREATE", "EDIT");
    private static final List<String> WORK_AND_EXPORT = List.of("VIEW", "CREATE", "EDIT", "EXPORT");
    private static final List<String> ALL_ACTIONS = List.of("VIEW", "CREATE", "EDIT", "DELETE", "EXPORT");
    private static final List<Module> MODULES = List.of(
            module("WORKBENCH", "工作台", VIEW, NO_SCOPE),
            module("COCKPIT", "管理驾驶舱", VIEW, NO_SCOPE),
            module("ANALYTICS", "统计分析", VIEW, NO_SCOPE),
            module("PERFORMANCE", "绩效考核", List.of("VIEW", "EXPORT"), OWNERSHIP_SCOPES),
            module("PERFORMANCE_ADJUSTMENT", "绩效调整", List.of("VIEW", "CREATE", "EDIT", "DELETE"), OWNERSHIP_SCOPES),
            module("RD_PROJECT", "研发项目", ALL_ACTIONS, SCOPES_BY_WIDTH),
            module("RD_TASK", "研发任务", ALL_ACTIONS, SCOPES_BY_WIDTH),
            module("ISSUE", "需求与 Bug", WORK_AND_EXPORT, SCOPES_BY_WIDTH),
            module("PRESALES_SUPPORT", "售前技术支持", WORK_AND_EXPORT, SCOPES_BY_WIDTH),
            module("INTEGRATION_PROJECT", "集成项目", ALL_ACTIONS, SCOPES_BY_WIDTH),
            module("INTEGRATION_TASK", "交付任务", WORK, SCOPES_BY_WIDTH),
            module("PRODUCT", "产品管理", WORK_AND_EXPORT, OWNERSHIP_SCOPES),
            module("DEVICE_MODEL", "设备管理", ALL_ACTIONS, OWNERSHIP_SCOPES),
            module("DOCUMENT", "文档中心", WORK, NO_SCOPE),
            module("COMMENT", "评论中心", List.of("VIEW", "CREATE", "EDIT", "DELETE"), NO_SCOPE)
    );

    private PermissionCatalog() {
    }

    public static List<Module> modules() {
        return MODULES;
    }

    public static Module find(String code) {
        String moduleCode = switch (code == null ? "" : code) {
            case "HARDWARE_PRODUCT", "SOFTWARE_PRODUCT" -> "PRODUCT";
            default -> code;
        };
        return MODULES.stream().filter(module -> module.code().equals(moduleCode)).findFirst().orElse(null);
    }

    static Module require(String code) {
        return MODULES.stream().filter(module -> module.code().equals(code)).findFirst()
                .orElseThrow(() -> SystemChecks.field("moduleCode", "业务模块无效"));
    }

    static int scopePriority(String scope) {
        if (NOT_APPLICABLE.equals(scope)) return 0;
        int index = scope == null ? -1 : SCOPES_BY_WIDTH.indexOf(scope);
        return index < 0 ? -1 : SCOPES_BY_WIDTH.size() - index;
    }

    private static Module module(String code, String label, List<String> actions, List<String> scopes) {
        return new Module(code, label, actions, scopes, true);
    }

    public record Module(String code, String label, List<String> actions, List<String> scopes, boolean menuSupported) {

        String adminScope() {
            return scopes.getFirst();
        }
    }
}
