package com.prdmanage.module.rd;

import static com.prdmanage.module.access.TargetType.RD_PROJECT;
import static com.prdmanage.module.access.TargetType.RD_TASK;

import com.prdmanage.common.ApiException;
import com.prdmanage.common.BusinessClock;
import com.prdmanage.common.CurrentUser;
import com.prdmanage.common.PageResult;
import com.prdmanage.module.access.ObjectAccessService;
import com.prdmanage.module.access.ObjectKey;
import com.prdmanage.module.rd.RdTypes.Member;
import com.prdmanage.module.rd.RdTypes.MemberWrite;
import com.prdmanage.module.system.OperationAudit;
import com.prdmanage.module.system.SystemLookups;
import java.util.Map;
import java.util.Set;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
class RdMemberService {
    private final RdMemberMapper members;
    private final RdProjectLocks locks;
    private final ObjectAccessService access;
    private final SystemLookups lookups;
    private final OperationAudit audit;
    private final BusinessClock clock;

    RdMemberService(RdMemberMapper members, RdProjectLocks locks, ObjectAccessService access, SystemLookups lookups,
                    OperationAudit audit, BusinessClock clock) {
        this.members = members;
        this.locks = locks;
        this.access = access;
        this.lookups = lookups;
        this.audit = audit;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public PageResult<Member> list(CurrentUser actor, long projectId, int pageNum, int pageSize) {
        access.requireReadable(actor, new ObjectKey(RD_PROJECT, projectId));
        long offset = RdQueries.offset(pageNum, pageSize);
        var rows = members.list(projectId, offset, pageSize, access.scope(actor, RD_TASK, "t"), clock.businessDate());
        return new PageResult<>(rows, members.count(projectId), pageNum, pageSize);
    }

    @Transactional(readOnly = true)
    public Member detail(CurrentUser actor, long projectId, long userId) {
        access.requireReadable(actor, new ObjectKey(RD_PROJECT, projectId));
        return row(actor, projectId, userId);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Member create(CurrentUser actor, long projectId, MemberWrite input) {
        if (input.userId() == null) {
            throw RdChecks.field("userId", "请选择项目成员");
        }
        writable(actor, projectId);
        lookups.requireActiveUser(input.userId(), "userId");
        members.insert(projectId, input.userId(), input, clock.utcDateTime());
        audit.record(actor.id(), RD_PROJECT.name(), projectId, "ADD_MEMBER");
        return row(actor, projectId, input.userId());
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Member update(CurrentUser actor, long projectId, long userId, MemberWrite input) {
        if (input.userId() != null && input.userId() != userId) {
            throw RdChecks.field("userId", "成员账号与路径不一致");
        }
        writable(actor, projectId);
        row(actor, projectId, userId);
        members.update(projectId, userId, input, clock.utcDateTime());
        audit.record(actor.id(), RD_PROJECT.name(), projectId, "UPDATE_MEMBER");
        return row(actor, projectId, userId);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void delete(CurrentUser actor, long projectId, long userId) {
        writable(actor, projectId);
        row(actor, projectId, userId);
        var openTasks = members.openTasks(projectId, userId);
        if (!openTasks.isEmpty()) {
            throw new ApiException(HttpStatus.CONFLICT, "DEPENDENCY_EXISTS", "成员仍参与未结束的任务",
                    Map.of("conflicts", openTasks), null);
        }
        members.delete(projectId, userId);
        audit.record(actor.id(), RD_PROJECT.name(), projectId, "REMOVE_MEMBER");
    }

    private void writable(CurrentUser actor, long projectId) {
        var state = locks.acquire(Set.of(projectId), Set.of(projectId), false).get(projectId);
        access.requireReadable(actor, new ObjectKey(RD_PROJECT, projectId));
        state.requireUsable();
    }

    private Member row(CurrentUser actor, long projectId, long userId) {
        return members.find(projectId, userId, access.scope(actor, RD_TASK, "t"), clock.businessDate())
                .orElseThrow(RdChecks::notFound);
    }
}
