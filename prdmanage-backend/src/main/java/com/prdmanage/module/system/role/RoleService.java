package com.prdmanage.module.system.role;

import com.prdmanage.common.ApiException;
import com.prdmanage.common.BusinessClock;
import com.prdmanage.common.PageResult;
import com.prdmanage.module.system.OperationAudit;
import com.prdmanage.module.system.SystemChecks;
import com.prdmanage.module.system.role.RoleTypes.Role;
import com.prdmanage.module.system.role.RoleTypes.RoleFilter;
import com.prdmanage.module.system.role.RoleTypes.RoleMembers;
import com.prdmanage.module.system.role.RoleTypes.RoleOption;
import com.prdmanage.module.system.role.RoleTypes.RoleWrite;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class RoleService {

    private final RoleMapper mapper;
    private final BusinessClock clock;
    private final OperationAudit audit;

    RoleService(RoleMapper mapper, BusinessClock clock, OperationAudit audit) {
        this.mapper = mapper;
        this.clock = clock;
        this.audit = audit;
    }

    @Transactional(readOnly = true)
    public PageResult<Role> list(String q, String roleSource, String status, int page, int size) {
        var filter = filter(q, roleSource, status);
        var paging = SystemChecks.page(page, size);
        return new PageResult<>(mapper.list(filter, paging.offset(), paging.size()), mapper.count(filter), page, size);
    }

    public List<Role> export(String q, String roleSource, String status, long offset, int limit) {
        return mapper.list(filter(q, roleSource, status), offset, limit);
    }

    public Role get(long id) {
        return mapper.get(id, false).orElseThrow(SystemChecks::notFound);
    }

    public List<RoleOption> options() {
        return mapper.options();
    }

    public List<RoleOption> userDirectRoles(long userId) {
        return mapper.userDirectRoles(userId);
    }

    public List<RoleOption> userInheritedRoles(long userId) {
        return mapper.userInheritedRoles(userId);
    }

    public List<RoleOption> departmentRoles(long departmentId) {
        return mapper.departmentRoles(departmentId);
    }

    @Transactional
    public Role create(RoleWrite data, long actor) {
        String code = SystemChecks.code(data.roleCode(), "roleCode");
        if (com.prdmanage.module.performance.review.ReviewTemplates.NAMES.containsKey(code.toUpperCase(java.util.Locale.ROOT))
                || java.util.Set.of("支持组员","支持组长","研发组员","研发组长").contains(data.name().strip()))
            throw SystemChecks.field("name","绩效角色由独立目录管理");
        long id = mapper.insert(code, data, clock.utcDateTime());
        audit.record(actor, "ROLE", id, "CREATE");
        return get(id);
    }

    @Transactional
    public Role update(long id, RoleWrite data, long actor) {
        var before = lock(id, data.version());
        String code = SystemChecks.code(data.roleCode(), "roleCode");
        if (com.prdmanage.module.performance.review.ReviewTemplates.NAMES.containsKey(code.toUpperCase(java.util.Locale.ROOT))
                || java.util.Set.of("支持组员","支持组长","研发组员","研发组长").contains(data.name().strip()))
            throw SystemChecks.field("name","绩效角色由独立目录管理");
        if (before.systemAdministrator() || (before.builtin() && !before.roleCode().equals(code))) {
            throw new ApiException(HttpStatus.FORBIDDEN, "OPERATION_FORBIDDEN", "系统预置角色受保护");
        }
        mapper.update(id, code, data, clock.utcDateTime());
        audit.record(actor, "ROLE", id, "UPDATE");
        return get(id);
    }

    @Transactional
    public Role setActive(long id, Long version, boolean active, long actor) {
        var before = lock(id, version);
        protectBuiltin(before);
        String status = active ? "ACTIVE" : "DISABLED";
        if (status.equals(before.status())) throw SystemChecks.invalidTransition();
        mapper.changeStatus(id, status, clock.utcDateTime());
        audit.record(actor, "ROLE", id, active ? "ENABLE" : "DISABLE");
        return get(id);
    }

    @Transactional
    public void delete(long id, long version, long actor) {
        var before = lock(id, version);
        protectBuiltin(before);
        if (mapper.assigned(id)) {
            throw new ApiException(HttpStatus.CONFLICT, "DEPENDENCY_EXISTS", "请先移除角色的用户与部门分配");
        }
        mapper.delete(id);
        audit.record(actor, "ROLE", id, "DELETE");
    }

    @Transactional(readOnly = true)
    public RoleMembers members(long id) {
        return mapper.members(get(id));
    }

    @Transactional
    public RoleMembers saveMembers(long id, RoleMembers input, long actor) {
        var role = lock(id, input.version());
        if (role.systemAdministrator() && !input.departmentIds().isEmpty()) {
            throw SystemChecks.field("departmentIds", "系统管理员角色只能直接分配给用户");
        }
        var before = mapper.members(role);
        var users = Assignment.compare(before.userIds(), input.userIds());
        var departments = Assignment.compare(before.departmentIds(), input.departmentIds());
        if (users.empty() && departments.empty()) return before;
        requireAssignable(role, users, departments);
        var now = clock.utcDateTime();
        mapper.saveUsers(role, users.added(), users.removed(), now);
        mapper.saveDepartments(id, departments.added(), departments.removed(), now);
        mapper.touch(id, now);
        for (long userId : users.changed()) audit.record(actor, "USER", userId, "UPDATE_USER_ROLES");
        audit.record(actor, "ROLE", id, "UPDATE_MEMBERS");
        return new RoleMembers(role.version() + 1, ordered(input.departmentIds()), ordered(input.userIds()));
    }

    private void requireAssignable(Role role, Assignment users, Assignment departments) {
        if (!"ACTIVE".equals(role.status()) && (!users.added().isEmpty() || !departments.added().isEmpty())) {
            throw SystemChecks.field("roleId", "停用角色不可新增成员");
        }
        if (!new HashSet<>(mapper.lockUsers(users.changed())).containsAll(users.added())) {
            throw SystemChecks.field("userIds", "请仅添加有效的启用用户");
        }
        if (!new HashSet<>(mapper.lockDepartments(departments.changed())).containsAll(departments.added())) {
            throw SystemChecks.field("departmentIds", "请仅添加有效的启用部门");
        }
    }

    private Role lock(long id, Long version) {
        var role = mapper.get(id, true).orElseThrow(SystemChecks::notFound);
        SystemChecks.version(role.version(), version);
        return role;
    }

    private static void protectBuiltin(Role role) {
        if (role.builtin()) {
            throw new ApiException(HttpStatus.FORBIDDEN, "OPERATION_FORBIDDEN", "系统预置角色不可停用或删除");
        }
    }

    private static RoleFilter filter(String q, String source, String status) {
        source = SystemChecks.text(source);
        status = SystemChecks.text(status);
        if (source != null && !Set.of("BUILTIN", "CUSTOM").contains(source)) {
            throw SystemChecks.field("roleSource", "角色来源无效");
        }
        return new RoleFilter(SystemChecks.pattern(q), source, status == null ? null : SystemChecks.status(status));
    }

    private static List<Long> ordered(List<Long> ids) {
        return ids.stream().distinct().sorted().toList();
    }

    private record Assignment(Set<Long> added, Set<Long> removed) {
        static Assignment compare(List<Long> before, List<Long> after) {
            var added = new TreeSet<>(after);
            added.removeAll(new TreeSet<>(before));
            var removed = new TreeSet<>(before);
            removed.removeAll(new TreeSet<>(after));
            return new Assignment(added, removed);
        }

        boolean empty() {
            return added.isEmpty() && removed.isEmpty();
        }

        Set<Long> changed() {
            var ids = new TreeSet<>(added);
            ids.addAll(removed);
            return ids;
        }
    }
}
