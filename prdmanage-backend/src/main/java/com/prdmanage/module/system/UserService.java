package com.prdmanage.module.system;

import static com.prdmanage.module.system.role.RoleTypes.COLLABORATOR;
import static com.prdmanage.module.system.role.RoleTypes.SYS_ADMIN;

import com.prdmanage.common.BusinessClock;
import com.prdmanage.common.CurrentUser;
import com.prdmanage.common.PageResult;
import com.prdmanage.module.auth.PasswordPolicy;
import com.prdmanage.module.system.permission.PermissionService;
import com.prdmanage.module.system.SystemDtos.RoleWrite;
import com.prdmanage.module.system.SystemDtos.UserAuthorization;
import java.util.List;
import com.prdmanage.module.system.SystemDtos.PasswordReset;
import com.prdmanage.module.system.SystemDtos.User;
import com.prdmanage.module.system.SystemDtos.UserCreate;
import com.prdmanage.module.system.SystemDtos.UserOption;
import com.prdmanage.module.system.SystemDtos.UserWrite;
import java.util.Set;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class UserService {

    private static final Set<String> STATES = Set.of("ACTIVE", "DISABLED");
    private final UserMapper mapper;
    private final PasswordPolicy passwords;
    private final BusinessClock clock;
    private final OperationAudit audit;
    private final SystemRoleAssignments roles;
    private final PermissionService permissions;

    UserService(UserMapper mapper, PasswordPolicy passwords, BusinessClock clock, OperationAudit audit,
                SystemRoleAssignments roles, PermissionService permissions) {
        this.mapper = mapper;
        this.passwords = passwords;
        this.clock = clock;
        this.audit = audit;
        this.roles = roles;
        this.permissions = permissions;
    }

    @Transactional(readOnly = true)
    public PageResult<User> list(String q, String status, Long departmentId, Long roleId, int page, int size) {
        if (status != null && !STATES.contains(status)) {
            throw SystemChecks.field("status", "账号状态无效");
        }
        var result = mapper.list(SystemChecks.pattern(q), status, departmentId, roleId, SystemChecks.page(page, size));
        return new PageResult<>(views(result.items()), result.total(), result.pageNum(), result.pageSize());
    }

    @Transactional(readOnly = true)
    public PageResult<UserOption> options(String q, Long userId, boolean includeInactive, int page, int size) {
        var paging = SystemChecks.page(page, size);
        return userId == null ? mapper.options(SystemChecks.pattern(q), includeInactive, paging)
                : mapper.optionById(userId, paging);
    }

    @Transactional(readOnly = true)
    public User get(long id) {
        return views(List.of(mapper.get(id).orElseThrow(SystemChecks::notFound))).getFirst();
    }

    @Transactional(readOnly = true)
    public UserAuthorization authorization(long id) {
        var user = get(id);
        return new UserAuthorization(user.version(), user.directRoles(), user.inheritedRoles(),
                permissions.effectiveMatrix(id, user.systemAdmin()));
    }

    @Transactional
    public User setRoles(long id, RoleWrite data, long actor) {
        lock(id, data.version());
        roles.setUserRoles(id, data.roleIds());
        mapper.touch(id, clock.utcDateTime());
        audit.record(actor, "USER", id, "UPDATE_USER_ROLES");
        return get(id);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public User create(UserCreate data, long actor, String number) {
        requireEnabledDepartment(data.departmentId());
        String hash = passwords.hash(data.initialPassword(), "initialPassword");
        var create = new UserWrite(data.displayName(), data.departmentId(), data.jobTitle(),
                data.phone(), data.email(), false, null, data.roleIds());
        long id = mapper.insert(number == null ? nextLogin(data.displayName()) : number, create, hash,
                clock.utcDateTime());
        List<Long> desiredRoles = data.roleIds() == null
                ? List.of(roles.id(Boolean.TRUE.equals(data.systemAdmin()) ? SYS_ADMIN : COLLABORATOR)) : data.roleIds();
        roles.setUserRoles(id, desiredRoles);
        audit.record(actor, "USER", id, "CREATE");
        if (data.roleIds() != null) audit.record(actor, "USER", id, "CREATE_USER_ROLES");
        return get(id);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public long createFromOa(CurrentUser actor, String name, long department) {
        return createExternalPerson(actor, name, department, "OA_CREATE");
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public long createFromImport(CurrentUser actor, String name, long department) {
        return createExternalPerson(actor, name, department, "IMPORT_CREATE");
    }

    private long createExternalPerson(CurrentUser actor, String name, long department, String action) {
        requireEnabledDepartment(department);
        var input = new UserWrite(name, department, null, null, null, false, null, null);
        long id = mapper.insert(nextLogin(name), input, null, clock.utcDateTime());
        roles.setUserRoles(id, List.of(roles.id(COLLABORATOR)));
        audit.record(actor.id(), "USER", id, action);
        return id;
    }

    @Transactional
    public User update(long id, UserWrite data, long actor) {
        var current = lock(id, data.version());
        if (current.departmentId() != data.departmentId()) {
            requireEnabledDepartment(data.departmentId());
        }
        mapper.update(id, data, clock.utcDateTime());
        audit.record(actor, "USER", id, "UPDATE");
        if (data.roleIds() != null) {
            roles.setUserRoles(id, data.roleIds());
            audit.record(actor, "USER", id, "UPDATE_USER_ROLES");
        } else if (data.systemAdmin() != null) {
            roles.setLegacyAdmin(id, data.systemAdmin());
        }
        return get(id);
    }

    @Transactional
    public User disable(long id, long version, long actor) {
        var current = lock(id, version);
        if ("DISABLED".equals(current.status())) {
            throw SystemChecks.invalidTransition();
        }
        mapper.disable(id, clock.utcDateTime());
        audit.record(actor, "USER", id, "DISABLE");
        return get(id);
    }

    @Transactional
    public User enable(long id, long version, long actor) {
        var current = lock(id, version);
        if (!"DISABLED".equals(current.status())) {
            throw SystemChecks.invalidTransition();
        }
        mapper.enable(id, clock.utcDateTime());
        audit.record(actor, "USER", id, "ENABLE");
        return get(id);
    }

    @Transactional
    public User reset(long id, PasswordReset data, long actor) {
        var current = lock(id, data.version());
        if ("DISABLED".equals(current.status())) {
            throw SystemChecks.invalidTransition();
        }
        String hash = passwords.hash(data.newPassword(), "newPassword");
        mapper.reset(id, hash, clock.utcDateTime());
        audit.record(actor, "USER", id, "RESET_PASSWORD");
        return get(id);
    }

    private List<User> views(List<UserMapper.UserRow> rows) {
        var direct = roles.assignedRoles(true, rows.stream().map(UserMapper.UserRow::id).toList(), false);
        var inherited = roles.assignedRoles(false,
                rows.stream().map(UserMapper.UserRow::departmentId).distinct().toList(), true);
        return rows.stream().map(row -> row.view(direct.getOrDefault(row.id(), List.of()),
                inherited.getOrDefault(row.departmentId(), List.of()))).toList();
    }

    private String nextLogin(String name) {
        mapper.lockLoginNumberAllocation();
        return PersonLoginName.allocate(name, mapper::loginTaken);
    }

    private UserMapper.LockedUser lock(long id, Long version) {
        var user = mapper.lock(id).orElseThrow(SystemChecks::notFound);
        SystemChecks.version(user.version(), version);
        return user;
    }

    private void requireEnabledDepartment(long departmentId) {
        if (!mapper.departmentActive(departmentId)) {
            throw SystemChecks.field("departmentId", "请选择有效的启用部门");
        }
    }
}
