package com.prdmanage.module.file;

import com.prdmanage.module.access.ObjectKey;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Repository;

@Repository
class FileBindingMapper {
    private static final List<String> BINDING_TABLES = Arrays.stream(UploadPurpose.values())
            .map(UploadPurpose::table).distinct().toList();

    private final JdbcClient jdbc;

    FileBindingMapper(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    List<Long> list(long owner, UploadPurpose purpose) {
        return filter("SELECT file_id FROM %s WHERE %s = :owner".formatted(purpose.table(), purpose.ownerColumn()),
                purpose, " ORDER BY file_id FOR SHARE").param("owner", owner).query(Long.class).list();
    }

    Optional<ObjectKey> owner(long file, UploadPurpose purpose) {
        return switch (purpose) {
            case COMMENT_ATTACHMENT -> target(file, """
                    SELECT c.target_type, c.target_id FROM t_comment_attachment a
                    JOIN t_comment c ON c.id=a.comment_id AND c.state='ACTIVE' WHERE a.file_id=:file
                    """);
            case DOCUMENT_VERSION -> target(file, """
                    SELECT d.target_type, d.target_id FROM t_document_version v
                    JOIN t_document d ON d.id=v.document_id WHERE v.file_id=:file
                    """);
            default -> directOwner(file, purpose);
        };
    }

    private Optional<ObjectKey> directOwner(long file, UploadPurpose purpose) {
        return filter("SELECT %s FROM %s WHERE file_id = :file".formatted(purpose.ownerColumn(), purpose.table()),
                purpose, "").param("file", file).query(Long.class).optional()
                .map(id -> new ObjectKey(purpose.targetType(), id));
    }

    private Optional<ObjectKey> target(long file, String sql) {
        return jdbc.sql(sql).param("file", file).query(ObjectKey.class).optional();
    }

    boolean hasBinding(long file) {
        return BINDING_TABLES.stream().anyMatch(table -> existsIn(file, table));
    }

    private boolean existsIn(long file, String table) {
        return jdbc.sql("SELECT file_id FROM " + table + " WHERE file_id = :file FOR SHARE")
                .param("file", file).query(Long.class).optional().isPresent();
    }

    void insert(long owner, long file, UploadPurpose purpose, LocalDateTime now) {
        String extraColumn = purpose.bindingPurpose() == null ? "" : ", purpose";
        String extraValue = purpose.bindingPurpose() == null ? "" : ", :purpose";
        var query = jdbc.sql("""
                INSERT INTO %s (%s, file_id, create_time%s) VALUES (:owner, :file, :now%s)
                """.formatted(purpose.table(), purpose.ownerColumn(), extraColumn, extraValue));
        if (purpose.bindingPurpose() != null) {
            query.param("purpose", purpose.bindingPurpose());
        }
        query.param("owner", owner).param("file", file).param("now", now).update();
    }

    long insertDeviceImage(long model, long file, int order, ImagePreview.Dimensions dimensions, LocalDateTime now) {
        var key = new GeneratedKeyHolder();
        jdbc.sql("""
                INSERT INTO t_device_image (device_model_id,file_id,sort_order,width_px,height_px,create_time)
                VALUES (:model,:file,:order,:width,:height,:now)
                """).param("model", model).param("file", file).param("order", order)
                .param("width", dimensions.width()).param("height", dimensions.height()).param("now", now)
                .update(key, "id");
        return key.getKey().longValue();
    }

    void delete(long owner, long file, UploadPurpose purpose) {
        filter("DELETE FROM %s WHERE %s = :owner AND file_id = :file"
                        .formatted(purpose.table(), purpose.ownerColumn()), purpose, "")
                .param("owner", owner).param("file", file).update();
    }

    private JdbcClient.StatementSpec filter(String sql, UploadPurpose purpose, String suffix) {
        if (purpose.bindingPurpose() == null) {
            return jdbc.sql(sql + suffix);
        }
        return jdbc.sql(sql + " AND purpose = :purpose" + suffix).param("purpose", purpose.bindingPurpose());
    }
}
