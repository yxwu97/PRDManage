package com.prdmanage.module.rd.imp;

import static com.prdmanage.module.rd.imp.RdImportTypes.invalid;

import com.prdmanage.module.access.ObjectKey;
import com.prdmanage.module.access.TargetType;
import java.time.LocalDateTime;
import java.util.List;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Repository;

@Repository
class RdImportDocumentMapper {
    static final String THUMBNAIL = "研发项目导入：工作簿内嵌缩略图";

    private static final String VERSIONS = """
            SELECT d.id,d.target_type,d.target_id,v.file_id,v.description=:thumbnail AS thumbnail
            FROM t_document d LEFT JOIN t_document_version v ON d.current_version_id=v.id
            WHERE CAST(d.name AS BINARY)=CAST(:name AS BINARY)
            """;

    private final JdbcClient jdbc;

    RdImportDocumentMapper(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    CurrentDocument current(ObjectKey target, String name) {
        var records = jdbc.sql(VERSIONS + " AND d.target_type=:type AND d.target_id=:target ORDER BY d.id LIMIT 2 FOR UPDATE")
                .param("name", name).param("thumbnail", THUMBNAIL).param("type", target.targetType().name())
                .param("target", target.targetId()).query(CurrentDocument.class).list();
        if (records.size() > 1) throw invalid("AMBIGUOUS_DOCUMENT_NAME", "目标中有多个同名文档");
        return records.isEmpty() ? null : records.getFirst();
    }

    List<CurrentDocument> matching(String name, long currentId) {
        return jdbc.sql(VERSIONS + " AND v.file_id IS NOT NULL AND d.id<>:id ORDER BY thumbnail,d.id")
                .param("name", name).param("thumbnail", THUMBNAIL).param("id", currentId).query(CurrentDocument.class).list();
    }

    long create(ObjectKey target, String name, long user, LocalDateTime now) {
        long category = jdbc.sql("""
                SELECT i.id FROM t_dictionary_item i JOIN t_dictionary d ON d.id=i.dictionary_id
                WHERE d.dict_code='DOCUMENT_CATEGORY' AND i.item_code='DELIVERY'
                  AND d.status='ACTIVE' AND i.status='ACTIVE' FOR SHARE
                """).query(Long.class).optional().orElseThrow(() -> invalid("INVALID_DOCUMENT_CATEGORY", "交付资料文档分类不可用"));
        var key = new GeneratedKeyHolder();
        jdbc.sql("""
                INSERT INTO t_document(target_type,target_id,name,category_item_id,created_by,create_time,update_time)
                VALUES (:type,:target,:name,:category,:actor,:now,:now)
                """).param("type", target.targetType().name()).param("target", target.targetId()).param("name", name)
                .param("category", category).param("actor", user).param("now", now).update(key, "id");
        return key.getKeyAs(Number.class).longValue();
    }

    long insertVersion(long document, long file, boolean thumbnail, long actor, LocalDateTime now) {
        String version = nextVersion(document);
        var key = new GeneratedKeyHolder();
        jdbc.sql("""
                INSERT INTO t_document_version(document_id,version_no,file_id,description,uploaded_by,create_time)
                VALUES (:document,:version,:file,:description,:actor,:now)
                """).param("document", document).param("version", version).param("file", file)
                .param("description", thumbnail ? THUMBNAIL : "研发项目导入：附件原件")
                .param("actor", actor).param("now", now).update(key, "id");
        return key.getKeyAs(Number.class).longValue();
    }

    private String nextVersion(long document) {
        var existing = new java.util.HashSet<>(jdbc.sql("""
                SELECT version_no FROM t_document_version WHERE document_id=:document
                """).param("document", document).query(String.class).list());
        int version = 0;
        while (existing.contains("v1." + version)) version++;
        return "v1." + version;
    }

    void selectVersion(long document, long version, LocalDateTime now) {
        jdbc.sql("""
                UPDATE t_document SET version=version+IF(current_version_id IS NULL,0,1),current_version_id=:current,
                    update_time=:now WHERE id=:id
                """)
                .param("id", document).param("current", version).param("now", now).update();
    }

    record CurrentDocument(long id, TargetType targetType, long targetId, Long fileId, Boolean thumbnail) {
        boolean isThumbnail() { return Boolean.TRUE.equals(thumbnail); }
    }
}
