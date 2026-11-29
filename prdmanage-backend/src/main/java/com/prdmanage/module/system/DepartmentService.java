package com.prdmanage.module.system;

import com.prdmanage.common.BusinessClock;
import com.prdmanage.common.PageResult;
import com.prdmanage.module.system.SystemDtos.Department;
import com.prdmanage.module.system.SystemDtos.DepartmentTree;
import com.prdmanage.module.system.SystemDtos.DepartmentWrite;
import com.prdmanage.module.system.SystemDtos.MoveDepartment;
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

    DepartmentService(DepartmentMapper mapper, BusinessClock clock, OperationAudit audit) {
        this.mapper = mapper;
        this.clock = clock;
        this.audit = audit;
    }

    @Transactional(readOnly = true)
    public PageResult<Department> list(String q, String status, int page, int size) {
        return mapper.list(SystemChecks.pattern(q), status == null ? null : SystemChecks.status(status),
                SystemChecks.page(page, size));
    }

    public Department get(long id) {
        return mapper.get(id).orElseThrow(SystemChecks::notFound);
    }

    public List<DepartmentTree> tree() {
        List<Department> ordered = mapper.treeNodes();
        var nodes = new HashMap<Long, DepartmentTree>();
        for (Department department : ordered) {
            nodes.put(department.id(), new DepartmentTree(department.id(), department.parentId(),
                    department.deptNo(), department.name(), department.leaderId(), department.status(),
                    department.description(), department.sortOrder(), department.version(), new ArrayList<>()));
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
        return get(id);
    }

    @Transactional
    public Department update(long id, DepartmentWrite data, long actor) {
        mapper.lockTree();
        Department current = lock(id);
        SystemChecks.version(current.version(), data.version());
        if (!Objects.equals(current.parentId(), data.parentId())) {
            validateParent(id, data.parentId());
        }
        validateLeader(current.leaderId(), data.leaderId());
        mapper.update(id, data, clock.utcDateTime());
        audit.record(actor, "DEPARTMENT", id, "UPDATE");
        return get(id);
    }

    @Transactional
    public Department move(long id, MoveDepartment data, long actor) {
        mapper.lockTree();
        Department current = lock(id);
        SystemChecks.version(current.version(), data.version());
        if (!Objects.equals(current.parentId(), data.parentId())) {
            validateParent(id, data.parentId());
            mapper.move(id, data.parentId(), clock.utcDateTime());
            audit.record(actor, "DEPARTMENT", id, "MOVE");
        }
        return get(id);
    }

    private Department lock(long id) {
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
