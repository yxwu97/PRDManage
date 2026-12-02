package com.prdmanage.module.catalog;

import static com.prdmanage.module.catalog.CatalogTypes.*;

import com.prdmanage.common.BusinessClock;
import com.prdmanage.common.CurrentUser;
import com.prdmanage.common.PageResult;
import com.prdmanage.module.access.ObjectAccessService;
import com.prdmanage.module.access.ObjectKey;
import com.prdmanage.module.access.TargetType;
import com.prdmanage.module.file.FileBindingService;
import com.prdmanage.module.system.OperationAudit;
import com.prdmanage.module.system.SystemLookups;
import java.util.List;
import java.util.Objects;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
class DeviceService {

    private final DeviceMapper mapper;
    private final ObjectAccessService access;
    private final SystemLookups lookups;
    private final OperationAudit audit;
    private final BusinessClock clock;
    private final FileBindingService files;

    DeviceService(DeviceMapper mapper, ObjectAccessService access, SystemLookups lookups, OperationAudit audit,
                  BusinessClock clock, FileBindingService files) {
        this.mapper = mapper;
        this.access = access;
        this.lookups = lookups;
        this.audit = audit;
        this.clock = clock;
        this.files = files;
    }

    @Transactional(readOnly = true)
    public PageResult<Device> list(CurrentUser actor, DeviceFilters filters, String sort, int page, int size) {
        if (filters.productId() != null) access.requireReadable(actor, new ObjectKey(TargetType.HARDWARE_PRODUCT, filters.productId()));
        if (filters.softwareProductId() != null) {
            access.requireReadable(actor, new ObjectKey(TargetType.SOFTWARE_PRODUCT, filters.softwareProductId()));
        }
        long offset = CatalogChecks.offset(page, size);
        var selection = mapper.selection(actor, filters);
        return new PageResult<>(mapper.list(selection, sort, offset, size), mapper.count(selection), page, size);
    }

    @Transactional(readOnly = true)
    public Device detail(CurrentUser actor, long id) {
        readable(actor, id);
        return record(actor, id);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Device create(CurrentUser actor, DeviceWrite data) {
        validate(actor, data, null);
        long id = mapper.create(data, clock.utcDateTime());
        audit(actor, id, "CREATE");
        return record(actor, id);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Device update(CurrentUser actor, long id, DeviceWrite data) {
        var before = lock(actor, id, data.version());
        validate(actor, data, before.maintainerId());
        mapper.update(id, data, clock.utcDateTime());
        audit(actor, id, "UPDATE");
        return record(actor, id);
    }

    @Transactional(readOnly = true)
    public List<Image> images(CurrentUser actor, long id) {
        readable(actor, id);
        return mapper.images(id);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Image addImage(CurrentUser actor, long id, AddImage data) {
        lock(actor, id, data.version());
        long image = files.bindDeviceImage(actor, id, data.fileId(), data.sortOrder());
        mapper.touch(id, clock.utcDateTime());
        audit(actor, id, "IMAGE_ADD");
        return mapper.image(id, image);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Image sortImage(CurrentUser actor, long id, long image, SortImage data) {
        lock(actor, id, data.version());
        mapper.image(id, image);
        mapper.sortImage(id, image, data.sortOrder());
        mapper.touch(id, clock.utcDateTime());
        audit(actor, id, "IMAGE_SORT");
        return mapper.image(id, image);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Device thumbnail(CurrentUser actor, long id, Thumbnail data) {
        lock(actor, id, data.version());
        if (data.imageId() != null) mapper.image(id, data.imageId());
        mapper.thumbnail(id, data.imageId(), clock.utcDateTime());
        audit(actor, id, "THUMBNAIL_UPDATE");
        return record(actor, id);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Device removeImage(CurrentUser actor, long id, long image, long version) {
        var current = lock(actor, id, version);
        Image old = mapper.image(id, image);
        var now = clock.utcDateTime();
        if (Objects.equals(current.thumbnailImageId(), image)) mapper.thumbnail(id, null, now);
        else mapper.touch(id, now);
        files.unbindDeviceImage(id, old.fileId());
        audit(actor, id, "IMAGE_REMOVE");
        return record(actor, id);
    }

    @Transactional(readOnly = true)
    public List<Compatibility> compatibility(CurrentUser actor, long id) {
        readable(actor, id);
        return mapper.compatibility(actor, id);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public List<Compatibility> setCompatibility(CurrentUser actor, long id, long softwareVersion, CompatibilityWrite data) {
        readable(actor, id);
        mapper.lock(id);
        long software = mapper.softwareParent(softwareVersion);
        access.requireReadable(actor, new ObjectKey(TargetType.SOFTWARE_PRODUCT, software));
        mapper.setCompatibility(id, softwareVersion, data.description(), clock.utcDateTime());
        audit(actor, id, "COMPATIBILITY_UPDATE");
        return mapper.compatibility(actor, id);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public List<Compatibility> removeCompatibility(CurrentUser actor, long id, long softwareVersion) {
        readable(actor, id);
        mapper.lock(id);
        long software = mapper.softwareParent(softwareVersion);
        access.requireReadable(actor, new ObjectKey(TargetType.SOFTWARE_PRODUCT, software));
        if (mapper.removeCompatibility(id, softwareVersion) == 0) throw CatalogChecks.missing();
        audit(actor, id, "COMPATIBILITY_REMOVE");
        return mapper.compatibility(actor, id);
    }

    private void validate(CurrentUser actor, DeviceWrite data, Long oldMaintainer) {
        access.requireReadable(actor, new ObjectKey(TargetType.HARDWARE_PRODUCT, data.productId()));
        CatalogChecks.dates(data.releasedOn(), data.discontinuedOn());
        if (data.maintainerId() != null && !Objects.equals(data.maintainerId(), oldMaintainer)) {
            lookups.requireActiveUser(data.maintainerId(), "maintainerId");
        }
    }

    private Device record(CurrentUser actor, long id) {
        return mapper.find(actor, id).orElseThrow(CatalogChecks::missing);
    }

    private void readable(CurrentUser actor, long id) {
        access.requireReadable(actor, new ObjectKey(TargetType.DEVICE_MODEL, id));
    }

    private DeviceMapper.LockedDevice lock(CurrentUser actor, long id, Long version) {
        readable(actor, id);
        var current = mapper.lock(id);
        CatalogChecks.version(version, current.version());
        return current;
    }

    private void audit(CurrentUser actor, long id, String action) {
        audit.record(actor.id(), TargetType.DEVICE_MODEL.name(), id, action);
    }
}
