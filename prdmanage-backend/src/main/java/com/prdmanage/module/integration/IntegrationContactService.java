package com.prdmanage.module.integration;

import static com.prdmanage.module.integration.IntegrationTypes.*;

import com.prdmanage.common.BusinessClock;
import com.prdmanage.common.CurrentUser;
import com.prdmanage.common.PageResult;
import com.prdmanage.module.access.ObjectAccessService;
import com.prdmanage.module.access.ObjectKey;
import com.prdmanage.module.access.TargetType;
import com.prdmanage.module.system.OperationAudit;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
class IntegrationContactService {
    private final IntegrationContactMapper contacts;
    private final IntegrationProjectService projects;
    private final ObjectAccessService access;
    private final OperationAudit audit;
    private final BusinessClock clock;

    IntegrationContactService(IntegrationContactMapper contacts, IntegrationProjectService projects,
                              ObjectAccessService access, OperationAudit audit, BusinessClock clock) {
        this.contacts = contacts;
        this.projects = projects;
        this.access = access;
        this.audit = audit;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public PageResult<Contact> list(CurrentUser actor, long project, int page, int size) {
        readable(actor, project);
        var rows = contacts.list(project, IntegrationChecks.offset(page, size), size);
        return new PageResult<>(rows, contacts.count(project), page, size);
    }

    @Transactional(readOnly = true)
    public Contact detail(CurrentUser actor, long project, long id) {
        readable(actor, project);
        return find(project, id, false);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Contact create(CurrentUser actor, long project, ContactWrite data) {
        projects.shareWritable(actor, project);
        long id = contacts.create(project, data, clock.utcDateTime());
        record(actor, id, "CREATE");
        return find(project, id, false);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Contact update(CurrentUser actor, long project, long id, ContactWrite data) {
        projects.shareWritable(actor, project);
        IntegrationChecks.version(find(project, id, true).version(), data.version());
        contacts.update(project, id, data, clock.utcDateTime());
        record(actor, id, "UPDATE");
        return find(project, id, false);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void delete(CurrentUser actor, long project, long id, long version) {
        projects.shareWritable(actor, project);
        IntegrationChecks.version(find(project, id, true).version(), version);
        contacts.delete(project, id, version);
        record(actor, id, "DELETE");
    }

    private Contact find(long project, long id, boolean lock) {
        return contacts.find(project, id, lock).orElseThrow(IntegrationChecks::missing);
    }

    private void readable(CurrentUser actor, long project) {
        access.requireReadable(actor, new ObjectKey(TargetType.INTEGRATION_PROJECT, project));
    }

    private void record(CurrentUser actor, long id, String action) {
        audit.record(actor.id(), "INTEGRATION_CONTACT", id, action);
    }
}
