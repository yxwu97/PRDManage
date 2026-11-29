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
class InstalledDeviceService {
    private final InstalledDeviceMapper devices;
    private final IntegrationProjectService projects;
    private final ObjectAccessService access;
    private final OperationAudit audit;
    private final BusinessClock clock;

    InstalledDeviceService(InstalledDeviceMapper devices, IntegrationProjectService projects,
                           ObjectAccessService access, OperationAudit audit, BusinessClock clock) {
        this.devices = devices;
        this.projects = projects;
        this.access = access;
        this.audit = audit;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public PageResult<InstalledDevice> list(CurrentUser actor, long project, DeviceFilter filter,
                                           String sort, int page, int size) {
        readable(actor, project);
        if (filter.deviceModelId() != null) model(actor, filter.deviceModelId());
        if (filter.warrantyFrom() != null && filter.warrantyTo() != null && filter.warrantyFrom().isAfter(filter.warrantyTo())) {
            throw IntegrationChecks.field("warrantyTo", "质保截止筛选不能早于起始日期");
        }
        var query = devices.selection(actor, access, project, filter);
        var rows = devices.list(query, sort, IntegrationChecks.offset(page, size), size);
        return new PageResult<>(rows, devices.count(query), page, size);
    }

    @Transactional(readOnly = true)
    public InstalledDevice detail(CurrentUser actor, long project, long id) {
        readable(actor, project);
        var row = find(project, id);
        model(actor, row.deviceModelId());
        return row;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public InstalledDevice create(CurrentUser actor, long project, DeviceWrite data) {
        var parent = projects.shareWritable(actor, project);
        model(actor, data.deviceModelId());
        WarrantyDates.databaseDate(data.installedOn(), "installedOn");
        var expiry = WarrantyDates.expiresOn(parent.acceptedOn(), data.warrantyDuration(), data.warrantyUnit());
        long id = devices.create(project, data, expiry, clock.utcDateTime());
        record(actor, id, "CREATE");
        return find(project, id);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public InstalledDevice update(CurrentUser actor, long project, long id, DeviceWrite data) {
        var parent = projects.shareWritable(actor, project);
        lock(project, id, data.version());
        model(actor, data.deviceModelId());
        WarrantyDates.databaseDate(data.installedOn(), "installedOn");
        var expiry = WarrantyDates.expiresOn(parent.acceptedOn(), data.warrantyDuration(), data.warrantyUnit());
        devices.update(project, id, data, expiry, clock.utcDateTime());
        record(actor, id, "UPDATE");
        return find(project, id);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void delete(CurrentUser actor, long project, long id, long version) {
        projects.shareWritable(actor, project);
        lock(project, id, version);
        devices.delete(project, id, version);
        record(actor, id, "DELETE");
    }

    private void lock(long project, long id, Long version) {
        IntegrationChecks.version(devices.lockVersion(project, id).orElseThrow(IntegrationChecks::missing), version);
    }

    private InstalledDevice find(long project, long id) {
        return devices.find(project, id).orElseThrow(IntegrationChecks::missing);
    }

    private void readable(CurrentUser actor, long project) {
        access.requireReadable(actor, new ObjectKey(TargetType.INTEGRATION_PROJECT, project));
    }

    private void model(CurrentUser actor, long model) {
        access.requireReadable(actor, new ObjectKey(TargetType.DEVICE_MODEL, model));
    }

    private void record(CurrentUser actor, long id, String action) {
        audit.record(actor.id(), "INSTALLED_DEVICE", id, action);
    }
}
