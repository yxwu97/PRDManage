package com.prdmanage.module.catalog;

import static com.prdmanage.module.catalog.CatalogTypes.*;

import com.prdmanage.common.BusinessClock;
import com.prdmanage.common.CurrentUser;
import com.prdmanage.common.PageResult;
import com.prdmanage.module.access.ObjectAccessService;
import com.prdmanage.module.access.ObjectKey;
import com.prdmanage.module.system.OperationAudit;
import com.prdmanage.module.system.SystemLookups;
import java.util.List;
import java.util.Objects;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ProductService {

    private final ProductMapper mapper;
    private final ObjectAccessService access;
    private final SystemLookups lookups;
    private final OperationAudit audit;
    private final BusinessClock clock;

    ProductService(ProductMapper mapper, ObjectAccessService access, SystemLookups lookups, OperationAudit audit,
                   BusinessClock clock) {
        this.mapper = mapper;
        this.access = access;
        this.lookups = lookups;
        this.audit = audit;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public PageResult<Product> list(CurrentUser actor, ProductFilters filters, String sort, int page, int size) {
        long offset = CatalogChecks.offset(page, size);
        var selection = mapper.selection(actor, filters);
        return new PageResult<>(mapper.list(selection, sort, offset, size), mapper.count(selection), page, size);
    }

    @Transactional(readOnly = true)
    public Product detail(CurrentUser actor, ProductType type, long id) {
        readable(actor, type, id);
        return product(type, id);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Product create(CurrentUser actor, ProductType type, ProductWrite input, String number) {
        validate(type, input, null);
        long id = mapper.insert(type, number, input, clock.utcDateTime());
        audit.record(actor.id(), type.target.name(), id, "CREATE");
        return product(type, id);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public long createFromOa(CurrentUser actor, String number, String name) {
        var input = new ProductWrite(name, Status.ACTIVE, null, null, null, null, null);
        return create(actor, ProductType.HARDWARE, input, number).id();
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Product update(CurrentUser actor, ProductType type, long id, ProductWrite input) {
        readable(actor, type, id);
        var current = mapper.lock(type, id);
        CatalogChecks.version(input.version(), current.version());
        validate(type, input, current.maintainerId());
        mapper.update(type, id, input, clock.utcDateTime());
        audit.record(actor.id(), type.target.name(), id, "UPDATE");
        return product(type, id);
    }

    @Transactional(readOnly = true)
    public List<SoftwareVersion> versions(CurrentUser actor, long id) {
        readable(actor, ProductType.SOFTWARE, id);
        return mapper.versions(id);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public SoftwareVersion createVersion(CurrentUser actor, long id, VersionWrite input) {
        lockSoftware(actor, id);
        long version = mapper.insertVersion(id, input, clock.utcDateTime());
        audit.record(actor.id(), ProductType.SOFTWARE.target.name(), id, "VERSION_CREATE");
        return mapper.version(id, version, false).orElseThrow(CatalogChecks::missing);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public SoftwareVersion editVersion(CurrentUser actor, long id, long version, VersionWrite input) {
        var product = lockSoftware(actor, id);
        var previous = mapper.version(id, version, true).orElseThrow(CatalogChecks::missing);
        CatalogChecks.version(input.version(), previous.version());
        if (Objects.equals(product.currentVersionId(), version) && input.releasedOn() == null) {
            throw CatalogChecks.field("releasedOn", "当前版本必须保留发布日期");
        }
        mapper.updateVersion(version, input, clock.utcDateTime());
        audit.record(actor.id(), ProductType.SOFTWARE.target.name(), id, "VERSION_UPDATE");
        return mapper.version(id, version, false).orElseThrow(CatalogChecks::missing);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Product publish(CurrentUser actor, long id, long version, PublishVersion input) {
        var product = lockSoftware(actor, id);
        CatalogChecks.version(input.version(), product.version());
        mapper.version(id, version, true).orElseThrow(CatalogChecks::missing);
        mapper.publish(id, version, input.releasedOn(), clock.utcDateTime());
        audit.record(actor.id(), ProductType.SOFTWARE.target.name(), id, "VERSION_PUBLISH");
        return product(ProductType.SOFTWARE, id);
    }

    private ProductMapper.LockedProduct lockSoftware(CurrentUser actor, long id) {
        readable(actor, ProductType.SOFTWARE, id);
        return mapper.lock(ProductType.SOFTWARE, id);
    }

    private void validate(ProductType type, ProductWrite input, Long previous) {
        if (type == ProductType.SOFTWARE && input.softwareType() == null) {
            throw CatalogChecks.field("softwareType", "请选择软件类型");
        }
        if (input.maintainerId() != null && !Objects.equals(input.maintainerId(), previous)) {
            lookups.requireActiveUser(input.maintainerId(), "maintainerId");
        }
    }

    private void readable(CurrentUser actor, ProductType type, long id) {
        access.requireReadable(actor, new ObjectKey(type.target, id));
    }

    private Product product(ProductType type, long id) {
        return mapper.find(type, id).orElseThrow(CatalogChecks::missing);
    }
}
