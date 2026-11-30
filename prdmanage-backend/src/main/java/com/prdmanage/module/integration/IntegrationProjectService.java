package com.prdmanage.module.integration;

import static com.prdmanage.module.integration.IntegrationTypes.*;

import com.prdmanage.common.BusinessClock;
import com.prdmanage.common.CurrentUser;
import com.prdmanage.common.PageResult;
import com.prdmanage.module.access.ObjectAccessService;
import com.prdmanage.module.access.ObjectKey;
import com.prdmanage.module.access.TargetType;
import com.prdmanage.module.integration.IntegrationProjectMapper.ProjectState;
import com.prdmanage.module.system.OperationAudit;
import com.prdmanage.module.system.SystemLookups;
import java.time.LocalDate;
import java.util.Objects;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class IntegrationProjectService {
    private final IntegrationProjectMapper projects;
    private final InstalledDeviceMapper devices;
    private final ObjectAccessService access;
    private final SystemLookups lookups;
    private final OperationAudit audit;
    private final BusinessClock clock;

    IntegrationProjectService(IntegrationProjectMapper projects, InstalledDeviceMapper devices, ObjectAccessService access,
                              SystemLookups lookups, OperationAudit audit, BusinessClock clock) {
        this.projects = projects;
        this.devices = devices;
        this.access = access;
        this.lookups = lookups;
        this.audit = audit;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public PageResult<Project> list(CurrentUser actor, ProjectFilter filter, String sort, int page, int size) {
        var query = projects.selection(actor, access, filter);
        var rows = projects.list(query, sort, IntegrationChecks.offset(page, size), size);
        return new PageResult<>(rows, projects.count(query), page, size);
    }

    @Transactional(readOnly = true)
    public Project detail(CurrentUser actor, long id) {
        return readable(actor, id);
    }

    @Transactional(readOnly = true)
    public PageResult<IssueLink> issues(CurrentUser actor, long id, int page, int size) {
        access.requireReadable(actor, key(id));
        var query = new IntegrationQuery();
        query.scope(access.scope(actor, TargetType.ISSUE, "i"), "issue_");
        query.where("i.integration_project_id=:project", "project", id);
        var rows = projects.issues(query, IntegrationChecks.offset(page, size), size);
        return new PageResult<>(rows, projects.issueCount(query), page, size);
    }

    @Transactional
    public Project create(CurrentUser actor, ProjectWrite data, String number) {
        var input = normalized(data);
        validate(input, null);
        long id = projects.create(number, input, clock.utcDateTime());
        record(actor, id, "CREATE");
        return find(id);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public long createFromOa(CurrentUser actor, String number, String name, long customerType) {
        var cleaned = OaCustomerNames.cleanProjectName(name);
        var input = new ProjectWrite(cleaned, cleaned, customerType, ProjectType.OTHER,
                null, null, null, null, null, null, null, null, null);
        return create(actor, input, number).id();
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Project update(CurrentUser actor, long id, ProjectWrite data) {
        var current = lock(actor, id, data.version());
        requireOpen(current);
        var input = normalized(data);
        validate(input, current);
        projects.update(id, input, clock.utcDateTime());
        record(actor, id, "UPDATE");
        return find(id);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Project transition(CurrentUser actor, long id, ProjectTransition data) {
        var current = lock(actor, id, data.version());
        var now = clock.utcDateTime();
        if (data.action() != ProjectAction.RESTORE) requireOpen(current);
        switch (data.action()) {
            case START -> projects.status(current, started(current), null, now);
            case TERMINATE -> projects.status(current, terminated(current), null, now);
            case ARCHIVE -> {
                if (current.status() == ProjectStatus.IN_PROGRESS || projects.unfinishedTasks(id)) {
                    throw IntegrationChecks.invalidAction();
                }
                projects.archive(current, actor.id(), now);
            }
            case RESTORE -> {
                if (!current.archived()) throw IntegrationChecks.invalidAction();
                projects.archive(current, null, now);
            }
        }
        record(actor, id, data.action().name());
        return find(id);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public AcceptanceResult accept(CurrentUser actor, long id, Acceptance data) {
        var current = lock(actor, id, data.version());
        requireOpen(current);
        if (current.status() != ProjectStatus.IN_PROGRESS && current.status() != ProjectStatus.ACCEPTED) {
            throw IntegrationChecks.invalidAction();
        }
        WarrantyDates.databaseDate(data.acceptedOn(), "acceptedOn");
        var now = clock.utcDateTime();
        projects.status(current, ProjectStatus.ACCEPTED, data.acceptedOn(), now);
        int calculated = 0;
        int pending = 0;
        for (var device : devices.warrantyRules(id)) {
            LocalDate end = WarrantyDates.expiresOn(data.acceptedOn(), device.warrantyDuration(), device.warrantyUnit());
            if (end == null) pending++;
            else calculated++;
            if (!Objects.equals(end, device.warrantyExpiresOn())) devices.setExpiry(id, device.id(), end, now);
        }
        record(actor, id, current.acceptedOn() == null ? "ACCEPT" : "CORRECT_ACCEPTANCE");
        return new AcceptanceResult(find(id), calculated, pending);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void delete(CurrentUser actor, long id, long version) {
        var current = lock(actor, id, version);
        requireOpen(current);
        if (current.status() != ProjectStatus.NOT_STARTED) throw IntegrationChecks.invalidAction();
        if (projects.hasRecords(id)) throw IntegrationChecks.dependency();
        access.requireNoCollaborationDependency(key(id));
        projects.delete(current);
        record(actor, id, "DELETE");
    }

    Project readable(CurrentUser actor, long id) {
        access.requireReadable(actor, key(id));
        return find(id);
    }

    ProjectState shareWritable(CurrentUser actor, long id) {
        access.requireReadable(actor, key(id));
        var project = projects.state(id, " FOR SHARE").orElseThrow(IntegrationChecks::missing);
        requireOpen(project);
        return project;
    }

    private Project find(long id) {
        return projects.find(id).orElseThrow(IntegrationChecks::missing);
    }

    private ProjectState lock(CurrentUser actor, long id, Long version) {
        access.requireReadable(actor, key(id));
        var row = projects.state(id, " FOR UPDATE").orElseThrow(IntegrationChecks::missing);
        IntegrationChecks.version(row.version(), version);
        return row;
    }

    private static ProjectWrite normalized(ProjectWrite data) {
        String name = OaCustomerNames.cleanProjectName(data.name());
        if (name.isEmpty()) throw IntegrationChecks.field("name", "项目名称不能为空");
        if (OaCustomerNames.length(name) > 120) throw IntegrationChecks.field("name", "项目名称不能超过 120 个字符");
        String aliases = OaCustomerNames.normalizeAndValidate(data.oaCustomerNames(), "oaCustomerNames");
        return new ProjectWrite(name, aliases, data.customerTypeItemId(), data.projectType(), data.partnerName(),
                data.province(), data.city(), data.address(), data.longitude(), data.latitude(), data.managerId(),
                data.description(), data.version());
    }

    private void validate(ProjectWrite data, ProjectState old) {
        if (old == null || old.customerTypeItemId() != data.customerTypeItemId()) {
            lookups.requireActiveDictionaryItem(data.customerTypeItemId(), "CUSTOMER_TYPE", "customerTypeItemId");
        }
        if (data.managerId() != null && (old == null || !Objects.equals(old.managerId(), data.managerId()))) {
            lookups.requireActiveUser(data.managerId(), "managerId");
        }
    }

    private static ProjectStatus started(ProjectState current) {
        if (current.status() != ProjectStatus.NOT_STARTED) throw IntegrationChecks.invalidAction();
        return ProjectStatus.IN_PROGRESS;
    }

    private static ProjectStatus terminated(ProjectState current) {
        if (current.status() != ProjectStatus.NOT_STARTED && current.status() != ProjectStatus.IN_PROGRESS) {
            throw IntegrationChecks.invalidAction();
        }
        return ProjectStatus.TERMINATED;
    }

    private static ObjectKey key(long id) {
        return new ObjectKey(TargetType.INTEGRATION_PROJECT, id);
    }

    private static void requireOpen(ProjectState project) {
        if (project.archived()) throw IntegrationChecks.archived();
    }

    private void record(CurrentUser actor, long id, String action) {
        audit.record(actor.id(), TargetType.INTEGRATION_PROJECT.name(), id, action);
    }
}
