package com.prdmanage.module.file;

import java.nio.charset.StandardCharsets;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Repository;

@Repository
class FileMapper {

    private static final String COLUMNS = """
            id, storage_key, original_name, upload_purpose, media_type, size_bytes, uploaded_by, state, expires_at
            """;
    private static final List<String> SUPPORTED_PURPOSES = Arrays.stream(UploadPurpose.values())
            .map(UploadPurpose::name).toList();

    private final JdbcClient jdbc;

    FileMapper(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    long create(String key, String name, UploadPurpose purpose, long actor, LocalDateTime now, LocalDateTime expires) {
        var ids = new GeneratedKeyHolder();
        jdbc.sql("""
                INSERT INTO t_file (storage_key, original_name, upload_purpose, uploaded_by, state,
                                    expires_at, create_time, update_time)
                VALUES (:key, :name, :purpose, :actor, 'UPLOADING', :expires, :now, :now)
                """).param("key", key.getBytes(StandardCharsets.US_ASCII)).param("name", name)
                .param("purpose", purpose.name()).param("actor", actor).param("expires", expires).param("now", now)
                .update(ids, "id");
        return ids.getKeyAs(Number.class).longValue();
    }

    Optional<StoredFile> get(long id) {
        return get(id, "");
    }

    Optional<StoredFile> lock(long id) {
        return get(id, " FOR UPDATE");
    }

    private Optional<StoredFile> get(long id, String lock) {
        return jdbc.sql("SELECT " + COLUMNS + " FROM t_file WHERE id = :id AND upload_purpose IN (:purposes)" + lock)
                .param("id", id).param("purposes", SUPPORTED_PURPOSES)
                .query(FileMapper::map).optional();
    }

    private static StoredFile map(ResultSet row, int count) throws SQLException {
        return new StoredFile(row.getLong("id"), new String(row.getBytes("storage_key"), StandardCharsets.US_ASCII),
                row.getString("original_name"), UploadPurpose.valueOf(row.getString("upload_purpose")),
                row.getString("media_type"), row.getObject("size_bytes", Long.class), row.getLong("uploaded_by"),
                FileState.valueOf(row.getString("state")), row.getObject("expires_at", LocalDateTime.class));
    }

    void finish(StoredFile file, String type, long size, LocalDateTime now, LocalDateTime expires) {
        int updated = jdbc.sql("""
                UPDATE t_file SET media_type = :type, size_bytes = :size, state = 'TEMP',
                                  expires_at = :expires, update_time = :now
                WHERE id = :id AND state = 'UPLOADING' AND expires_at > :now
                """).param("type", type).param("size", size).param("expires", expires).param("now", now)
                .param("id", file.id()).update();
        if (updated != 1) {
            throw FileErrors.unavailable();
        }
    }

    void failedUpload(long id, LocalDateTime now) {
        jdbc.sql("UPDATE t_file SET expires_at = :now, update_time = :now WHERE id = :id AND state = 'UPLOADING'")
                .param("now", now).param("id", id).update();
    }

    void transition(long id, FileState state, LocalDateTime expires, LocalDateTime now) {
        jdbc.sql("UPDATE t_file SET state = :state, expires_at = :expires, update_time = :now WHERE id = :id")
                .param("state", state.name()).param("expires", expires, Types.TIMESTAMP).param("now", now)
                .param("id", id).update();
    }

    List<Long> expired(LocalDateTime now, int limit) {
        return jdbc.sql("""
                SELECT id FROM t_file
                WHERE state IN ('UPLOADING', 'TEMP', 'UNBOUND', 'PURGING') AND expires_at <= :now
                  AND upload_purpose IN (:purposes)
                ORDER BY expires_at, id LIMIT :limit
                """).param("now", now).param("limit", limit).param("purposes", SUPPORTED_PURPOSES)
                .query(Long.class).list();
    }

    boolean purged(long id, LocalDateTime lease, LocalDateTime now) {
        return jdbc.sql("""
                UPDATE t_file SET state = 'PURGED', expires_at = NULL, update_time = :now
                WHERE id = :id AND state = 'PURGING' AND expires_at = :lease
                """).param("id", id).param("lease", lease).param("now", now).update() == 1;
    }
}
