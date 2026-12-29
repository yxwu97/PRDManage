package com.prdmanage.module.document;

import com.prdmanage.module.access.ObjectKey;
import com.prdmanage.module.access.OaSourcePolicy;
import com.prdmanage.module.access.TargetType;
import com.prdmanage.module.document.DocumentTypes.VersionItem;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.time.LocalDateTime;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Repository;

@Repository
class DocumentMapper {

    static final String VERSION_COLUMNS = """
            v.id AS version_id, v.version_no, f.id AS file_id, f.original_name, f.media_type,
            f.size_bytes, v.description, v.uploaded_by, uploader.display_name AS uploader_name,
            v.create_time AS version_created
            """;
    static final String VERSION_JOINS = """
            JOIN t_file f ON f.id=v.file_id
            JOIN t_user uploader ON uploader.id=v.uploaded_by
            """;

    private final JdbcClient jdbc;

    DocumentMapper(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    // The caller has checked visibility and holds the target lock. Comments are independent.
    void requireWritableLink(ObjectKey target) {
        switch (target.targetType()) {
            case PRESALES_SUPPORT -> OaSourcePolicy.requireSupportWritable(jdbc, target.targetId());
            case ISSUE -> OaSourcePolicy.requireManual(jdbc.sql("SELECT EXISTS(SELECT 1 FROM t_issue_oa_source WHERE issue_id=?)")
                    .param(target.targetId()).query(Boolean.class).single());
            default -> { }
        }
    }

    Optional<State> find(long id, boolean lock) {
        return jdbc.sql("SELECT target_type,target_id,version FROM t_document WHERE id=:id" + (lock ? " FOR UPDATE" : ""))
                .param("id", id).query(State.class).optional();
    }

    long insert(ObjectKey target, String name, long categoryItemId, long actor, LocalDateTime now) {
        var key = new GeneratedKeyHolder();
        jdbc.sql("""
                INSERT INTO t_document(target_type,target_id,name,category_item_id,created_by,create_time,update_time)
                VALUES (:type,:target,:name,:category,:actor,:now,:now)
                """).param("type", target.targetType().name()).param("target", target.targetId())
                .param("name", name).param("category", categoryItemId).param("actor", actor).param("now", now)
                .update(key, "id");
        return key.getKeyAs(Number.class).longValue();
    }

    long insertVersion(long documentId, long fileId, String versionNo, String description, long actor, LocalDateTime now) {
        var key = new GeneratedKeyHolder();
        jdbc.sql("""
                INSERT INTO t_document_version(document_id,version_no,file_id,description,uploaded_by,create_time)
                VALUES (:document,:number,:file,:description,:actor,:now)
                """).param("document", documentId).param("number", versionNo)
                .param("file", fileId).param("description", description, Types.VARCHAR)
                .param("actor", actor).param("now", now).update(key, "id");
        return key.getKeyAs(Number.class).longValue();
    }

    void selectCurrent(long documentId, long versionId, long version, LocalDateTime now) {
        jdbc.sql("""
                UPDATE t_document SET current_version_id=:current, version=:version, update_time=:now WHERE id=:id
                """).param("current", versionId).param("version", version).param("now", now).param("id", documentId)
                .update();
    }

    boolean categoryAvailable(long id) {
        return jdbc.sql("""
                SELECT i.id FROM t_dictionary_item i JOIN t_dictionary d ON d.id=i.dictionary_id
                WHERE i.id=:id AND d.dict_code='DOCUMENT_CATEGORY' AND d.status='ACTIVE' AND i.status='ACTIVE' FOR SHARE
                """).param("id", id).query(Long.class).optional().isPresent();
    }

    boolean hasVersionNo(long documentId, String versionNo) {
        return jdbc.sql("SELECT id FROM t_document_version WHERE document_id=:id AND version_no=:number")
                .param("id", documentId).param("number", versionNo).query(Long.class).optional().isPresent();
    }

    Optional<VersionItem> version(long documentId, long versionId) {
        return jdbc.sql("SELECT " + VERSION_COLUMNS + " FROM t_document_version v " + VERSION_JOINS
                + " WHERE v.document_id=:document AND v.id=:version")
                .param("document", documentId).param("version", versionId).query(DocumentMapper::mapVersion).optional();
    }

    long versionAtCommit(long documentId, long versionId) {
        // Versions are append-only under the document lock. The first version commits at revision zero.
        return jdbc.sql("SELECT COUNT(*) - 1 FROM t_document_version WHERE document_id=:id AND id<=:saved")
                .param("id", documentId).param("saved", versionId).query(Long.class).single();
    }

    static VersionItem mapVersion(ResultSet row, int index) throws SQLException {
        return new VersionItem(row.getLong("version_id"), row.getString("version_no"), row.getLong("file_id"),
                row.getString("original_name"), row.getString("media_type"), row.getLong("size_bytes"),
                row.getString("description"), row.getLong("uploaded_by"), row.getString("uploader_name"),
                row.getObject("version_created", LocalDateTime.class));
    }

    record State(TargetType targetType, long targetId, long version) {
        ObjectKey target() {
            return new ObjectKey(targetType, targetId);
        }
    }
}
