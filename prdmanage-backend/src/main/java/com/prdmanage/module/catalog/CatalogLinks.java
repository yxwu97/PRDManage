package com.prdmanage.module.catalog;

import static com.prdmanage.module.catalog.CatalogTypes.*;

import com.prdmanage.common.CurrentUser;
import com.prdmanage.common.PageResult;
import com.prdmanage.module.access.ObjectAccessService;
import com.prdmanage.module.access.ObjectKey;
import com.prdmanage.module.access.TargetType;
import java.util.List;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class CatalogLinks {

    private static final String RELATION = """
            FROM t_device_model d
            JOIN t_device_version_compatibility c ON c.device_model_id=d.id
            JOIN t_software_version version ON version.id=c.software_version_id
            """;
    private final JdbcClient jdbc;
    private final ObjectAccessService access;

    CatalogLinks(JdbcClient jdbc, ObjectAccessService access) {
        this.jdbc = jdbc;
        this.access = access;
    }

    @Transactional(readOnly = true)
    public List<Product> related(CurrentUser actor, ProductType type, long id) {
        access.requireReadable(actor, new ObjectKey(type.target, id));
        var query = new CatalogQuery();
        boolean hardware = type == ProductType.HARDWARE;
        String scope = query.scope(access.scope(actor,
                hardware ? TargetType.SOFTWARE_PRODUCT : TargetType.HARDWARE_PRODUCT, hardware ? "s" : "p"), "parent");
        String model = query.scope(access.scope(actor, TargetType.DEVICE_MODEL, "d"), "related");
        String from = hardware ? ProductMapper.SOFTWARE : ProductMapper.HARDWARE;
        String relation = hardware ? "d.product_id=:id AND version.software_product_id=s.id"
                : "version.software_product_id=:id AND d.product_id=p.id";
        return query.statement(jdbc, from + " WHERE " + scope + " AND EXISTS (SELECT 1 "
                + RELATION + " WHERE " + relation + " AND " + model + ") ORDER BY name,id")
                .param("id", id).query(Product.class).list();
    }

    @Transactional(readOnly = true)
    public PageResult<IssueLink> issues(CurrentUser actor, TargetType type, long id, int page, int size) {
        access.requireReadable(actor, new ObjectKey(type, id));
        String column = switch (type) {
            case DEVICE_MODEL -> "device_model_id";
            case HARDWARE_PRODUCT -> "product_id";
            case SOFTWARE_PRODUCT -> "software_product_id";
            default -> throw CatalogChecks.missing();
        };
        var query = new CatalogQuery();
        var scope = query.scope(access.scope(actor, TargetType.ISSUE, "i"), "issues");
        String from = " FROM t_issue i WHERE i." + column + "=:id AND " + scope;
        long offset = CatalogChecks.offset(page, size);
        var items = query.statement(jdbc, "SELECT i.id,i.issue_no,i.title,i.type,i.status,i.update_time" + from
                        + " ORDER BY i.update_time DESC,i.id DESC LIMIT :limit OFFSET :offset")
                .param("id", id).param("offset", offset).param("limit", size).query(IssueLink.class).list();
        int total = query.statement(jdbc, "SELECT COUNT(*)" + from).param("id", id).query(Integer.class).single();
        return new PageResult<>(items, total, page, size);
    }

    @Transactional(readOnly = true)
    public PageResult<InstalledDevice> installed(CurrentUser actor, long id, int page, int size) {
        access.requireReadable(actor, new ObjectKey(TargetType.DEVICE_MODEL, id));
        var query = new CatalogQuery();
        var scope = query.scope(access.scope(actor, TargetType.INTEGRATION_PROJECT, "p"), "project");
        String from = """
                FROM t_installed_device d JOIN t_integration_project p ON p.id=d.project_id
                WHERE d.device_model_id=:id AND
                """ + scope;
        long offset = CatalogChecks.offset(page, size);
        var items = query.statement(jdbc, """
                SELECT d.id,d.project_id,p.name project_name,d.name,d.location,d.serial_no,d.status,d.warranty_expires_on
                """ + from + " ORDER BY d.update_time DESC,d.id DESC LIMIT :limit OFFSET :offset")
                .param("id", id).param("offset", offset).param("limit", size).query(InstalledDevice.class).list();
        int total = query.statement(jdbc, "SELECT COUNT(*) " + from).param("id", id).query(Integer.class).single();
        return new PageResult<>(items, total, page, size);
    }
}
