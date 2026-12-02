package com.prdmanage.module.system.permission;

import static com.prdmanage.module.system.permission.PermissionCatalog.*;
import static com.prdmanage.module.system.role.RoleTypes.SYS_ADMIN;

import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.prdmanage.common.ApiException;
import com.prdmanage.common.BusinessClock;
import com.prdmanage.common.CurrentUser;
import com.prdmanage.common.PageResult;
import com.prdmanage.module.system.OperationAudit;
import com.prdmanage.module.system.SystemChecks;
import com.prdmanage.module.system.permission.PermissionCatalog.Module;
import com.prdmanage.module.system.permission.PermissionMapper.Grant;
import com.prdmanage.module.system.role.RoleTypes.RoleOption;
import jakarta.validation.constraints.NotNull;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class PermissionService {

    private final PermissionMapper mapper;
    private final BusinessClock clock;
    private final OperationAudit audit;

    PermissionService(PermissionMapper mapper, BusinessClock clock, OperationAudit audit) {
        this.mapper = mapper;
        this.clock = clock;
        this.audit = audit;
    }

    @Transactional(readOnly = true)
    public EffectiveSnapshot effectiveSnapshot(long userId, boolean systemAdmin) {
        var grants = mapper.effectiveGrants(userId, systemAdmin);
        var codes = new ArrayList<>(grants.stream().map(Grant::roleCode).distinct().toList());
        if (systemAdmin && !codes.contains(SYS_ADMIN)) codes.addFirst(SYS_ADMIN);
        var rows = effectiveRows(grants, systemAdmin);
        var actions = new LinkedHashMap<String, List<String>>();
        rows.forEach(row -> actions.put(row.moduleCode(), row.actions()));
        return new EffectiveSnapshot(List.copyOf(codes),
                rows.stream().filter(MatrixRow::menuVisible).map(MatrixRow::moduleCode).toList(), actions);
    }

    @Transactional(readOnly = true)
    public List<MatrixRow> effectiveMatrix(long userId, boolean systemAdmin) {
        return effectiveRows(mapper.effectiveGrants(userId, systemAdmin), systemAdmin);
    }

    public boolean hasAction(CurrentUser actor, String moduleCode, String actionCode) {
        if (actor == null) return false;
        if (actor.systemAdmin()) return true;
        var module = PermissionCatalog.find(moduleCode);
        return module != null && actionCode != null && module.actions().contains(actionCode)
                && mapper.hasAction(actor.id(), module.code(), actionCode);
    }

    public String effectiveScope(CurrentUser actor, String moduleCode) {
        if (actor == null) return null;
        if (actor.systemAdmin()) return ALL;
        var module = PermissionCatalog.find(moduleCode);
        return module == null ? null : widest(module, mapper.scopeOptions(actor.id(), module.code()));
    }

    public List<Long> accessibleDepartmentIds(long userId, String scopeCode) {
        if (DEPT_ONLY.equals(scopeCode)) return mapper.departmentIds(userId, false);
        if (DEPT_AND_SUB.equals(scopeCode)) return mapper.departmentIds(userId, true);
        return List.of();
    }

    @Transactional(readOnly = true)
    public PageResult<MatrixRow> matrix(Long roleId, String moduleCode, int page, int size) {
        var paging = SystemChecks.page(page, size);
        var modules = selectedModules(moduleCode);
        int count = (roleId == null ? mapper.countRoles() : 1) * modules.size();
        return new PageResult<>(matrixRows(roleId, modules, paging.offset(), paging.size()), count, page, size);
    }

    public List<MatrixRow> export(Long roleId, String moduleCode, long offset, int limit) {
        return matrixRows(roleId, selectedModules(moduleCode), offset, limit);
    }

    @Transactional(readOnly = true)
    public MatrixRow get(long roleId, String moduleCode) {
        var module = PermissionCatalog.require(moduleCode);
        var role = role(roleId, false);
        return roleRow(role, module, mapper.grants(List.of(role.id()), module.code()));
    }

    @Transactional
    public MatrixRow save(long roleId, String moduleCode, ModuleWrite input, long actorId) {
        var module = PermissionCatalog.require(moduleCode);
        var role = role(roleId, true);
        if (SYS_ADMIN.equals(role.roleCode())) {
            throw new ApiException(HttpStatus.FORBIDDEN, "OPERATION_FORBIDDEN", "系统管理员权限只读");
        }
        var configuration = validated(module, input);
        var current = roleRow(role, module, mapper.grants(List.of(roleId), moduleCode));
        if (current.menuVisible() == configuration.menuVisible() && current.actions().equals(configuration.actions())
                && current.scopeCode().equals(configuration.scopeCode())) {
            return current;
        }
        mapper.save(roleId, moduleCode, configuration.menuVisible(), configuration.actions(), configuration.scopeCode(),
                clock.utcDateTime());
        audit.record(actorId, "ROLE", roleId, "UPDATE_PERMISSIONS",
                JsonNodeFactory.instance.objectNode().put("moduleCode", moduleCode));
        return roleRow(role, module, mapper.grants(List.of(roleId), moduleCode));
    }

    private RoleOption role(long id, boolean lock) {
        return mapper.role(id, lock).orElseThrow(SystemChecks::notFound);
    }

    private static List<Module> selectedModules(String code) {
        String filter = SystemChecks.text(code);
        return filter == null ? PermissionCatalog.modules() : List.of(PermissionCatalog.require(filter));
    }

    private List<MatrixRow> matrixRows(Long roleId, List<Module> modules, long offset, int limit) {
        int start = (int) (offset % modules.size());
        int roleLimit = (start + limit + modules.size() - 1) / modules.size();
        List<RoleOption> roles = roleId == null ? mapper.roles(offset / modules.size(), roleLimit)
                : (offset >= modules.size() ? noRows(roleId) : List.of(role(roleId, false)));
        var grants = mapper.grants(roles.stream().map(RoleOption::id).toList(),
                modules.size() == 1 ? modules.getFirst().code() : null).stream()
                .filter(grant -> grant.moduleCode() != null)
                .collect(Collectors.groupingBy(grant -> new RoleModule(grant.roleId(), grant.moduleCode())));
        return roles.stream().flatMap(role -> modules.stream().map(module ->
                        roleRow(role, module, grants.getOrDefault(new RoleModule(role.id(), module.code()), List.of()))))
                .skip(start).limit(limit).toList();
    }

    private List<RoleOption> noRows(long roleId) {
        role(roleId, false);
        return List.of();
    }

    private static List<MatrixRow> effectiveRows(List<Grant> grants, boolean admin) {
        var byModule = grants.stream().filter(grant -> grant.moduleCode() != null)
                .collect(Collectors.groupingBy(Grant::moduleCode));
        var administrator = grants.stream().filter(grant -> SYS_ADMIN.equals(grant.roleCode()))
                .map(Grant::role).findFirst().orElse(null);
        return PermissionCatalog.modules().stream().map(module -> admin
                ? roleRow(administrator, module, List.of(), true)
                : roleRow(null, module, byModule.getOrDefault(module.code(), List.of()), false)).toList();
    }

    private static MatrixRow roleRow(RoleOption role, Module module, List<Grant> grants) {
        return roleRow(role, module, grants, SYS_ADMIN.equals(role.roleCode()));
    }

    private static MatrixRow roleRow(RoleOption role, Module module, List<Grant> grants, boolean admin) {
        if (admin) return row(role, module, module.menuSupported(), module.actions(), module.adminScope(),
                role == null ? List.of() : List.of(role));
        var actions = module.actions().stream().filter(action -> grants.stream().anyMatch(grant -> grant.action(action)))
                .toList();
        boolean menu = module.menuSupported() && grants.stream().anyMatch(Grant::menuVisible);
        var scope = widest(module, grants.stream().filter(grant -> grant.action("VIEW")).map(Grant::scopeCode).toList());
        var sources = grants.stream()
                .filter(grant -> grant.menuVisible() || actions.stream().anyMatch(grant::action))
                .map(Grant::role).distinct().toList();
        return row(role, module, menu, actions, scope == null ? NOT_APPLICABLE : scope, sources);
    }

    private static MatrixRow row(RoleOption role, Module module, boolean menu, List<String> actions,
                                 String scope, List<RoleOption> sources) {
        return new MatrixRow(role == null ? null : role.id(), role == null ? null : role.roleCode(),
                role == null ? null : role.name(), module.code(), module.label(), menu, actions, scope, sources);
    }

    private static String widest(Module module, List<String> scopes) {
        return scopes.stream().filter(scope -> scope != null && module.scopes().contains(scope))
                .max(Comparator.comparingInt(PermissionCatalog::scopePriority)).orElse(null);
    }

    private static ModuleWrite validated(Module module, ModuleWrite input) {
        if (input.actions().stream().anyMatch(action -> !module.actions().contains(action))) {
            throw SystemChecks.field("actions", "选择的操作超出此模块支持范围");
        }
        if (input.menuVisible() && !module.menuSupported()) {
            throw SystemChecks.field("menuVisible", "此模块无可配置菜单");
        }
        var actions = module.actions().stream().filter(input.actions()::contains).toList();
        String scope = SystemChecks.text(input.scopeCode());
        if (!actions.contains("VIEW") || module.scopes().equals(List.of(NOT_APPLICABLE))) {
            if (scope != null && !NOT_APPLICABLE.equals(scope)) {
                throw SystemChecks.field("scopeCode", "本授权没有适用的数据范围");
            }
            scope = NOT_APPLICABLE;
        } else if (scope == null || !module.scopes().contains(scope)) {
            throw SystemChecks.field("scopeCode", "请选择此模块支持的数据范围");
        }
        return new ModuleWrite(input.menuVisible(), actions, scope);
    }

    public record EffectiveSnapshot(List<String> roleCodes, List<String> menus, Map<String, List<String>> permissions) {
    }

    public record MatrixRow(Long roleId, String roleCode, String roleName, String moduleCode, String moduleLabel,
                            boolean menuVisible, List<String> actions, String scopeCode, List<RoleOption> sourceRoles) {
    }

    public record ModuleWrite(@NotNull Boolean menuVisible, @NotNull List<@NotNull String> actions, String scopeCode) {
    }

    private record RoleModule(long roleId, String moduleCode) {
    }
}
