package com.prdmanage.module.system;

import com.prdmanage.common.BusinessClock;
import com.prdmanage.common.PageResult;
import com.prdmanage.module.system.SystemDtos.Department;
import com.prdmanage.module.system.SystemDtos.DepartmentTree;
import com.prdmanage.module.system.SystemDtos.DepartmentWrite;
import com.prdmanage.module.system.SystemDtos.MoveDepartment;
import com.prdmanage.module.system.SystemDtos.RoleWrite;
import com.prdmanage.module.system.SystemDtos.User;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Objects;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class DepartmentService {

    private final DepartmentMapper mapper;
    private final BusinessClock clock;
    private final OperationAudit audit;
    private final SystemRoleAssignments roles;
    private final UserService users;

    DepartmentService(DepartmentMapper mapper, BusinessClock clock, OperationAudit audit,
                      SystemRoleAssignments roles, UserService users) {
        this.mapper = mapper;
        this.clock = clock;
        this.audit = audit;
        this.roles = roles;
        this.users = users;
    }

    @Transactional(readOnly = true)
    public PageResult<Department> list(String q, String status, Long roleId, int page, int size) {
        var result = mapper.list(SystemChecks.pattern(q), status == null ? null : SystemChecks.status(status),
                roleId, SystemChecks.page(page, size));
        return new PageResult<>(views(result.items()), result.total(), result.pageNum(), result.pageSize());
    }

    @Transactional(readOnly = true)
    public Department get(long id) {
        return views(List.of(mapper.get(id).orElseThrow(SystemChecks::notFound))).getFirst();
    }

    @Transactional(readOnly = true)
    public PageResult<User> users(long id, String q, String status, int page, int size) {
        mapper.get(id).orElseThrow(SystemChecks::notFound);
        return users.list(q, status, id, null, page, size);
    }

    @Transactional
    public Department setRoles(long id, RoleWrite data, long actor) {
        var department = lock(id);
        SystemChecks.version(department.version(), data.version());
        roles.setDepartmentRoles(id, data.roleIds());
        mapper.touch(id, clock.utcDateTime());
        audit.record(actor, "DEPARTMENT", id, "UPDATE_DEPARTMENT_ROLES");
        return get(id);
    }

    @Transactional(readOnly = true)
    public List<DepartmentTree> tree() {
        List<Department> ordered = views(mapper.treeNodes());
        var nodes = new HashMap<Long, DepartmentTree>();
        for (Department department : ordered) {
            nodes.put(department.id(), new DepartmentTree(department.id(), department.parentId(),
                    department.deptNo(), department.name(), department.leaderId(), department.status(),
                    department.description(), department.sortOrder(), department.version(), new ArrayList<>(),
                    department.roles(), department.memberCount()));
        }
        var roots = new ArrayList<DepartmentTree>();
        for (Department department : ordered) {
            DepartmentTree node = nodes.get(department.id());
            if (department.parentId() == null) {
                roots.add(node);
            } else {
                nodes.get(department.parentId()).children().add(node);
            }
        }
        return roots;
    }

    @Transactional
    public Department create(DepartmentWrite data, long actor) {
        mapper.lockTree();
        validateParent(null, data.parentId());
        validateLeader(null, data.leaderId());
        long id = mapper.insert(data, clock.utcDateTime());
        audit.record(actor, "DEPARTMENT", id, "CREATE");
        saveRoles(id, data.roleIds(), actor);
        return get(id);
    }

    @Transactional
    public Department update(long id, DepartmentWrite data, long actor) {
        mapper.lockTree();
        var current = lock(id);
        SystemChecks.version(current.version(), data.version());
        if (!Objects.equals(current.parentId(), data.parentId())) {
            validateParent(id, data.parentId());
        }
        validateLeader(current.leaderId(), data.leaderId());
        mapper.update(id, data, clock.utcDateTime());
        audit.record(actor, "DEPARTMENT", id, "UPDATE");
        saveRoles(id, data.roleIds(), actor);
        return get(id);
    }

    @Transactional
    public Department move(long id, MoveDepartment data, long actor) {
        mapper.lockTree();
        var current = lock(id);
        SystemChecks.version(current.version(), data.version());
        if (!Objects.equals(current.parentId(), data.parentId())) {
            validateParent(id, data.parentId());
            mapper.move(id, data.parentId(), clock.utcDateTime());
            audit.record(actor, "DEPARTMENT", id, "MOVE");
        }
        return get(id);
    }

    private void saveRoles(long department, List<Long> desired, long actor) {
        if (desired == null) return;
        roles.setDepartmentRoles(department, desired);
        audit.record(actor, "DEPARTMENT", department, "UPDATE_DEPARTMENT_ROLES");
    }

    private List<Department> views(List<DepartmentMapper.DepartmentRow> rows) {
        var assigned = roles.assignedRoles(false, rows.stream().map(DepartmentMapper.DepartmentRow::id).toList(), false);
        return rows.stream().map(row -> row.view(assigned.getOrDefault(row.id(), List.of()))).toList();
    }

    private DepartmentMapper.DepartmentRow lock(long id) {
        return mapper.lock(id).orElseThrow(SystemChecks::notFound);
    }

    private void validateParent(Long departmentId, Long parentId) {
        Long cursor = parentId;
        while (cursor != null) {
            if (cursor.equals(departmentId)) {
                throw SystemChecks.field("parentId", "上级部门不能是当前部门或下级部门");
            }
            var ancestor = mapper.get(cursor).orElseThrow(
                    () -> SystemChecks.field("parentId", "上级部门不存在"));
            cursor = ancestor.parentId();
        }
    }

    private void validateLeader(Long previous, Long next) {
        if (next != null && !next.equals(previous) && !mapper.isEnabledUser(next)) {
            throw SystemChecks.field("leaderId", "请选择有效的启用人员");
        }
    }
}
