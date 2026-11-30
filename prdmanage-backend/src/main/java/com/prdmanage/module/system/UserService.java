package com.prdmanage.module.system;

import com.prdmanage.common.BusinessClock;
import com.prdmanage.common.CurrentUser;
import com.prdmanage.common.PageResult;
import com.prdmanage.module.auth.PasswordPolicy;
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

    UserService(UserMapper mapper, PasswordPolicy passwords, BusinessClock clock, OperationAudit audit) {
        this.mapper = mapper;
        this.passwords = passwords;
        this.clock = clock;
        this.audit = audit;
    }

    @Transactional(readOnly = true)
    public PageResult<User> list(String q, String status, Long departmentId, int page, int size) {
        if (status != null && !STATES.contains(status)) {
            throw SystemChecks.field("status", "账号状态无效");
        }
        return mapper.list(SystemChecks.pattern(q), status, departmentId, SystemChecks.page(page, size));
    }

    @Transactional(readOnly = true)
    public PageResult<UserOption> options(String q, Long userId, boolean includeInactive, int page, int size) {
        var paging = SystemChecks.page(page, size);
        return userId == null ? mapper.options(SystemChecks.pattern(q), includeInactive, paging)
                : mapper.optionById(userId, paging);
    }

    public User get(long id) {
        return mapper.get(id).orElseThrow(SystemChecks::notFound);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public User create(UserCreate data, long actor, String number) {
        requireEnabledDepartment(data.departmentId());
        String hash = passwords.hash(data.initialPassword(), "initialPassword");
        var create = new UserWrite(data.displayName(), data.departmentId(), data.jobTitle(),
                data.phone(), data.email(), Boolean.TRUE.equals(data.systemAdmin()), null);
        long id = mapper.insert(number == null ? nextLogin(data.displayName()) : number, create, hash,
                clock.utcDateTime());
        audit.record(actor, "USER", id, "CREATE");
        return get(id);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public long createFromOa(CurrentUser actor, String name, long department) {
        requireEnabledDepartment(department);
        var input = new UserWrite(name, department, null, null, null, false, null);
        long id = mapper.insert(nextLogin(name), input, null, clock.utcDateTime());
        audit.record(actor.id(), "USER", id, "OA_CREATE");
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
