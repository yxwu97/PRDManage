package com.prdmanage.module.catalog;

import static com.prdmanage.module.catalog.CatalogTypes.*;

import com.prdmanage.common.CurrentUser;
import com.prdmanage.module.access.ObjectAccessService;
import com.prdmanage.module.access.TargetType;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Repository;

@Repository
class ProductMapper {

    static final String HARDWARE = """
            SELECT p.id,'HARDWARE' product_type,p.product_no,p.name,p.status,NULL software_type,p.maintainer_id,
              person.display_name maintainer_name,p.description,NULL tech_architecture,NULL current_version_id,
              NULL current_version_no,NULL released_on,p.version,p.create_time,p.update_time
            FROM t_product p LEFT JOIN t_user person ON person.id=p.maintainer_id
            """;
    static final String SOFTWARE = """
            SELECT s.id,'SOFTWARE' product_type,s.product_no,s.name,s.status,s.software_type,s.maintainer_id,
              person.display_name maintainer_name,s.description,s.tech_architecture,s.current_version_id,
              v.version_no current_version_no,v.released_on,s.version,s.create_time,s.update_time
            FROM t_software_product s LEFT JOIN t_user person ON person.id=s.maintainer_id
            LEFT JOIN t_software_version v ON v.software_product_id=s.id AND v.id=s.current_version_id
            """;
    private static final String PRODUCT_ORDER = " ORDER BY ";
    private final JdbcClient jdbc;
    private final ObjectAccessService access;

    ProductMapper(JdbcClient jdbc, ObjectAccessService access) {
        this.jdbc = jdbc;
        this.access = access;
    }

    Selection selection(CurrentUser actor, ProductFilters filters) {
        var query = new CatalogQuery();
        String hardware = HARDWARE + " WHERE " + query.scope(access.scope(actor, TargetType.HARDWARE_PRODUCT, "p"), "hard");
        String software = SOFTWARE + " WHERE " + query.scope(access.scope(actor, TargetType.SOFTWARE_PRODUCT, "s"), "soft");
        if (filters.productType() == ProductType.HARDWARE) software += " AND 1=0";
        if (filters.productType() == ProductType.SOFTWARE || filters.softwareType() != null) hardware += " AND 1=0";
        if (filters.softwareType() != null) {
            software += query.bind("s.software_type=:softwareType", "softwareType", filters.softwareType().name());
        }
        String sql = "SELECT * FROM (" + hardware + " UNION ALL " + software + ") products WHERE 1=1";
        if (filters.q() != null && !filters.q().isBlank()) {
            sql += query.bind("(name LIKE :q ESCAPE '!' OR UPPER(product_no) LIKE UPPER(:q) ESCAPE '!')",
                    "q", CatalogQuery.like(filters.q()));
        }
        if (filters.status() != null) sql += query.bind("status=:status", "status", filters.status().name());
        return new Selection(query, sql);
    }

    List<Product> list(Selection selection, String sort, long offset, int limit) {
        String order = CatalogQuery.order(sort, Map.of("name", "name", "status", "status",
                "productNo", "product_no", "updateTime", "update_time"), "product_type ASC,");
        return selection.query().statement(jdbc, selection.sql() + PRODUCT_ORDER + order + " LIMIT :limit OFFSET :offset")
                .param("limit", limit).param("offset", offset).query(Product.class).list();
    }

    int count(Selection selection) {
        return selection.query().statement(jdbc, "SELECT COUNT(*) FROM (" + selection.sql() + ") counts")
                .query(Integer.class).single();
    }

    Optional<Product> find(ProductType type, long id) {
        String query = type == ProductType.HARDWARE ? HARDWARE + " WHERE p.id=:id" : SOFTWARE + " WHERE s.id=:id";
        return jdbc.sql(query).param("id", id).query(Product.class).optional();
    }

    LockedProduct lock(ProductType type, long id) {
        String currentVersion = type == ProductType.SOFTWARE ? "current_version_id" : "NULL AS current_version_id";
        return jdbc.sql("SELECT version,maintainer_id," + currentVersion + " FROM " + type.table + " WHERE id=:id FOR UPDATE")
                .param("id", id).query(LockedProduct.class).optional().orElseThrow(CatalogChecks::missing);
    }

    long insert(ProductType type, String number, ProductWrite input, LocalDateTime now) {
        String additional = type == ProductType.SOFTWARE ? ",software_type,tech_architecture" : "";
        String values = type == ProductType.SOFTWARE ? ",:softwareType,:architecture" : "";
        String sql = "INSERT INTO " + type.table + " (product_no,name,status,maintainer_id,description,create_time,update_time"
                + additional + ") VALUES(:productNo,:name,:status,:maintainerId,:description,:now,:now" + values + ")";
        var key = new GeneratedKeyHolder();
        bindProduct(jdbc.sql(sql), type, input, now).param("productNo", number).update(key, "id");
        return key.getKey().longValue();
    }

    void update(ProductType type, long id, ProductWrite input, LocalDateTime now) {
        String additional = type == ProductType.SOFTWARE ? ",software_type=:softwareType,tech_architecture=:architecture" : "";
        String sql = "UPDATE " + type.table + " SET name=:name,status=:status,"
                + "maintainer_id=:maintainerId,description=:description,update_time=:now,version=version+1"
                + additional + " WHERE id=:id";
        bindProduct(jdbc.sql(sql), type, input, now).param("id", id).update();
    }

    private JdbcClient.StatementSpec bindProduct(JdbcClient.StatementSpec query, ProductType type, ProductWrite input,
                                                  LocalDateTime now) {
        query.param("name", input.name().strip())
                .param("status", input.status().name()).param("maintainerId", input.maintainerId())
                .param("description", CatalogChecks.optional(input.description())).param("now", now);
        if (type == ProductType.SOFTWARE) {
            query.param("softwareType", input.softwareType().name()).param("architecture", CatalogChecks.optional(input.techArchitecture()));
        }
        return query;
    }

    List<SoftwareVersion> versions(long product) {
        return jdbc.sql("SELECT * FROM t_software_version WHERE software_product_id=:id ORDER BY update_time DESC,id DESC")
                .param("id", product).query(SoftwareVersion.class).list();
    }

    Optional<SoftwareVersion> version(long product, long id, boolean write) {
        return jdbc.sql("SELECT * FROM t_software_version WHERE software_product_id=:product AND id=:id"
                        + (write ? " FOR UPDATE" : ""))
                .param("product", product).param("id", id).query(SoftwareVersion.class).optional();
    }

    long insertVersion(long product, VersionWrite input, LocalDateTime now) {
        var key = new GeneratedKeyHolder();
        versionValues(jdbc.sql("""
                INSERT INTO t_software_version (software_product_id,version_no,released_on,changes,important_notice,
                  database_requirement,description,create_time,update_time)
                VALUES (:product,:no,:released,:changes,:notice,:database,:description,:now,:now)
                """), input, now).param("product", product).update(key, "id");
        return key.getKey().longValue();
    }

    void updateVersion(long id, VersionWrite input, LocalDateTime now) {
        versionValues(jdbc.sql("""
                UPDATE t_software_version SET version_no=:no,released_on=:released,changes=:changes,important_notice=:notice,
                  database_requirement=:database,description=:description,update_time=:now,version=version+1 WHERE id=:id
                """), input, now).param("id", id).update();
    }

    private JdbcClient.StatementSpec versionValues(JdbcClient.StatementSpec query, VersionWrite input, LocalDateTime now) {
        return query.param("no", input.versionNo().strip()).param("released", input.releasedOn())
                .param("changes", CatalogChecks.optional(input.changes())).param("notice", CatalogChecks.optional(input.importantNotice()))
                .param("database", CatalogChecks.optional(input.databaseRequirement()))
                .param("description", CatalogChecks.optional(input.description())).param("now", now);
    }

    void publish(long product, long version, LocalDate releasedOn, LocalDateTime now) {
        jdbc.sql("UPDATE t_software_version SET released_on=:date,update_time=:now,version=version+1 WHERE id=:version")
                .param("version", version).param("date", releasedOn).param("now", now).update();
        jdbc.sql("UPDATE t_software_product SET current_version_id=:version,update_time=:now,version=version+1 WHERE id=:id")
                .param("version", version).param("now", now).param("id", product).update();
    }

    record LockedProduct(long version, Long maintainerId, Long currentVersionId) {}
    record Selection(CatalogQuery query, String sql) {}
}
