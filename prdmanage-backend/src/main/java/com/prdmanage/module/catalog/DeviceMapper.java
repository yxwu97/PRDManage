package com.prdmanage.module.catalog;

import static com.prdmanage.module.catalog.CatalogTypes.*;

import com.prdmanage.common.CurrentUser;
import com.prdmanage.module.access.ObjectAccessService;
import com.prdmanage.module.access.TargetType;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Repository;

@Repository
class DeviceMapper {

    private static final String SELECT = """
            SELECT d.id,d.product_id,COALESCE(p.product_no,'') product_no,
              COALESCE(p.name,'') product_name,d.name,d.model_no,d.internal_model_no,
              d.status,d.released_on,d.discontinued_on,d.thumbnail_image_id,thumbnail.file_id thumbnail_file_id,
              d.maintainer_id,u.display_name maintainer_name,d.description,d.version,d.create_time,d.update_time
            FROM t_device_model d LEFT JOIN t_product p ON p.id=d.product_id AND %s
            LEFT JOIN t_user u ON u.id=d.maintainer_id
            LEFT JOIN t_device_image thumbnail ON thumbnail.device_model_id=d.id AND thumbnail.id=d.thumbnail_image_id
            """;
    private static final String IMAGE = """
            SELECT i.id,i.file_id,i.sort_order,i.width_px,i.height_px,f.original_name,f.media_type,f.size_bytes,i.create_time
            FROM t_device_image i JOIN t_file f ON f.id=i.file_id WHERE i.device_model_id=:model
            """;

    private final JdbcClient jdbc;
    private final ObjectAccessService access;

    DeviceMapper(JdbcClient jdbc, ObjectAccessService access) {
        this.jdbc = jdbc;
        this.access = access;
    }

    Selection selection(CurrentUser actor, DeviceFilters filters) {
        var query = new CatalogQuery();
        String sql = projection(query, actor) + " WHERE " + query.scope(access.scope(actor, TargetType.DEVICE_MODEL, "d"), "dev");
        if (filters.q() != null && !filters.q().isBlank()) {
            sql += query.bind("(d.name LIKE :q ESCAPE '!' OR d.model_no LIKE :q ESCAPE '!' OR d.internal_model_no LIKE :q ESCAPE '!')",
                    "q", CatalogQuery.like(filters.q()));
        }
        if (filters.status() != null) sql += query.bind("d.status=:status", "status", filters.status().name());
        if (filters.productId() != null) sql += query.bind("d.product_id=:productId", "productId", filters.productId());
        if (filters.softwareProductId() != null) {
            String softwareScope = query.scope(access.scope(actor, TargetType.SOFTWARE_PRODUCT, "s"), "soft");
            sql += query.bind("""
                    EXISTS(SELECT 1 FROM t_device_version_compatibility c
                           JOIN t_software_version v ON v.id=c.software_version_id
                           JOIN t_software_product s ON s.id=v.software_product_id
                           WHERE c.device_model_id=d.id AND s.id=:softwareId AND
                    """ + softwareScope + ")", "softwareId", filters.softwareProductId());
        }
        return new Selection(query, "SELECT * FROM (" + sql + ") devices");
    }

    List<Device> list(Selection selection, String sort, long offset, int limit) {
        String order = CatalogQuery.order(sort, Map.of("name", "name", "modelNo", "model_no",
                "status", "status", "updateTime", "update_time"), "");
        return selection.query().statement(jdbc, selection.sql() + " ORDER BY " + order + " LIMIT :limit OFFSET :offset")
                .param("limit", limit).param("offset", offset).query(Device.class).list();
    }

    int count(Selection selection) {
        return selection.query().statement(jdbc, "SELECT COUNT(*) FROM (" + selection.sql() + ") counts")
                .query(Integer.class).single();
    }

    Optional<Device> find(CurrentUser actor, long id) {
        var query = new CatalogQuery();
        String sql = projection(query, actor) + " WHERE d.id=:id";
        return query.statement(jdbc, sql).param("id", id).query(Device.class).optional();
    }

    private String projection(CatalogQuery query, CurrentUser actor) {
        return SELECT.formatted(query.scope(access.scope(actor, TargetType.HARDWARE_PRODUCT, "p"), "hard"));
    }

    LockedDevice lock(long id) {
        return jdbc.sql("SELECT version,product_id,maintainer_id,thumbnail_image_id FROM t_device_model WHERE id=:id FOR UPDATE")
                .param("id", id).query(LockedDevice.class).optional().orElseThrow(CatalogChecks::missing);
    }

    long create(DeviceWrite input, LocalDateTime now) {
        var key = new GeneratedKeyHolder();
        bindDevice(jdbc.sql("""
                INSERT INTO t_device_model(product_id,name,model_no,internal_model_no,status,released_on,discontinued_on,
                   maintainer_id,description,create_time,update_time)
                VALUES(:product,:name,:no,:internal,:status,:released,:discontinued,:maintainer,:description,:now,:now)
                """), input, now).update(key, "id");
        return key.getKey().longValue();
    }

    void update(long id, DeviceWrite input, LocalDateTime now) {
        bindDevice(jdbc.sql("""
                UPDATE t_device_model SET product_id=:product,name=:name,model_no=:no,internal_model_no=:internal,
                  status=:status,released_on=:released,discontinued_on=:discontinued,maintainer_id=:maintainer,
                  description=:description,update_time=:now,version=version+1 WHERE id=:id
                """), input, now).param("id", id).update();
    }

    private JdbcClient.StatementSpec bindDevice(JdbcClient.StatementSpec query, DeviceWrite input, LocalDateTime now) {
        return query.param("product", input.productId()).param("name", input.name().strip())
                .param("no", input.modelNo().strip()).param("internal", CatalogChecks.optional(input.internalModelNo()))
                .param("status", input.status().name()).param("released", input.releasedOn())
                .param("discontinued", input.discontinuedOn()).param("maintainer", input.maintainerId())
                .param("description", CatalogChecks.optional(input.description())).param("now", now);
    }

    List<Image> images(long id) {
        return jdbc.sql(IMAGE + " ORDER BY i.sort_order,i.id").param("model", id).query(Image.class).list();
    }

    Image image(long model, long image) {
        return jdbc.sql(IMAGE + " AND i.id=:image").param("model", model).param("image", image)
                .query(Image.class).optional().orElseThrow(CatalogChecks::missing);
    }

    void sortImage(long model, long image, int order) {
        jdbc.sql("UPDATE t_device_image SET sort_order=:sort WHERE device_model_id=:model AND id=:id")
                .param("sort", order).param("model", model).param("id", image).update();
    }

    void thumbnail(long model, Long image, LocalDateTime now) {
        jdbc.sql("UPDATE t_device_model SET thumbnail_image_id=:image,update_time=:now,version=version+1 WHERE id=:model")
                .param("image", image).param("now", now).param("model", model).update();
    }

    void touch(long model, LocalDateTime now) {
        jdbc.sql("UPDATE t_device_model SET version=version+1,update_time=:now WHERE id=:model")
                .param("model", model).param("now", now).update();
    }

    List<Compatibility> compatibility(CurrentUser actor, long id) {
        var query = new CatalogQuery();
        String scope = query.scope(access.scope(actor, TargetType.SOFTWARE_PRODUCT, "s"), "soft");
        return query.statement(jdbc, """
                SELECT v.id software_version_id,s.id software_product_id,s.name software_product_name,v.version_no,
                  v.released_on,c.description
                FROM t_device_version_compatibility c JOIN t_software_version v ON v.id=c.software_version_id
                JOIN t_software_product s ON s.id=v.software_product_id
                WHERE c.device_model_id=:model AND
                """ + scope + " ORDER BY s.name,s.id,v.version_no,v.id").param("model", id).query(Compatibility.class).list();
    }

    long softwareParent(long softwareVersion) {
        return jdbc.sql("""
                SELECT software_product_id FROM t_software_version WHERE id=:id FOR SHARE
                """).param("id", softwareVersion).query(Long.class).optional().orElseThrow(CatalogChecks::missing);
    }

    void setCompatibility(long model, long version, String description, LocalDateTime now) {
        jdbc.sql("""
                INSERT INTO t_device_version_compatibility(device_model_id,software_version_id,description,create_time,update_time)
                VALUES(:model,:version,:description,:now,:now)
                ON DUPLICATE KEY UPDATE description=:description,update_time=:now
                """).param("model", model).param("version", version).param("description", CatalogChecks.optional(description))
                .param("now", now).update();
    }

    int removeCompatibility(long model, long version) {
        return jdbc.sql("DELETE FROM t_device_version_compatibility WHERE device_model_id=:model AND software_version_id=:version")
                .param("model", model).param("version", version).update();
    }

    record LockedDevice(long version, long productId, Long maintainerId, Long thumbnailImageId) {}
    record Selection(CatalogQuery query, String sql) {}
}
