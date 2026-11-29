package com.prdmanage.module.document;

import com.prdmanage.common.CurrentUser;
import com.prdmanage.common.PageResult;
import com.prdmanage.module.access.CollaborationPage;
import com.prdmanage.module.access.CollaborationTargets;
import com.prdmanage.module.access.TargetType;
import com.prdmanage.module.document.DocumentTypes.Item;
import com.prdmanage.module.document.DocumentTypes.VersionItem;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class DocumentQueries {

    private static final String DOCUMENT_JOINS = """
            FROM t_document d
            JOIN visible_targets t ON t.target_type=d.target_type AND t.target_id=d.target_id
            JOIN t_dictionary_item category ON category.id=d.category_item_id
            JOIN t_document_version v ON v.document_id=d.id AND v.id=d.current_version_id
            """ + DocumentMapper.VERSION_JOINS + " WHERE 1=1";
    private static final String DOCUMENT_COLUMNS = """
            d.id,d.version,d.name,d.target_type,d.target_id,d.create_time,d.update_time,
            t.name AS target_name,t.number AS target_no,t.detail_path AS target_path,t.read_only,
            d.category_item_id,category.label AS category_label,
            """ + DocumentMapper.VERSION_COLUMNS;

    private final JdbcClient jdbc;
    private final CollaborationTargets targets;

    DocumentQueries(JdbcClient jdbc, CollaborationTargets targets) {
        this.jdbc = jdbc;
        this.targets = targets;
    }

    PageResult<Item> list(CurrentUser actor, Filter filter, CollaborationPage page) {
        var selection = targets.select(actor, filter.objectType(), filter.targetType(), filter.targetId(), null);
        var parameters = new LinkedHashMap<>(selection.parameters());
        String from = DOCUMENT_JOINS;
        if (filter.categoryItemId() != null) {
            from += " AND d.category_item_id=:category";
            parameters.put("category", filter.categoryItemId());
        }
        if (filter.q() != null && !filter.q().isBlank()) {
            from += " AND (d.name LIKE :keyword ESCAPE '!' OR v.description LIKE :keyword ESCAPE '!')";
            parameters.put("keyword", CollaborationTargets.like(filter.q()));
        }
        int count = jdbc.sql(selection.cte() + "SELECT COUNT(*) " + from).params(parameters)
                .query(Integer.class).single();
        var results = jdbc.sql(selection.cte() + "SELECT " + DOCUMENT_COLUMNS + from
                        + " ORDER BY d.update_time DESC,d.id DESC LIMIT :limit OFFSET :offset")
                .params(parameters).param("limit", page.size()).param("offset", page.offset())
                .query(DocumentQueries::map).list();
        return new PageResult<>(results, count, page.number(), page.size());
    }

    PageResult<VersionItem> versions(long documentId, CollaborationPage page) {
        int count = jdbc.sql("SELECT COUNT(*) FROM t_document_version WHERE document_id=:id")
                .param("id", documentId).query(Integer.class).single();
        var rows = jdbc.sql("SELECT " + DocumentMapper.VERSION_COLUMNS + " FROM t_document_version v "
                        + DocumentMapper.VERSION_JOINS + """
                         WHERE v.document_id=:id ORDER BY v.id DESC LIMIT :limit OFFSET :offset
                        """).param("id", documentId).param("limit", page.size()).param("offset", page.offset())
                .query(DocumentMapper::mapVersion).list();
        return new PageResult<>(rows, count, page.number(), page.size());
    }

    private static Item map(ResultSet row, int index) throws SQLException {
        return new Item(row.getLong("id"), row.getLong("version"), TargetType.valueOf(row.getString("target_type")),
                row.getLong("target_id"), row.getString("target_name"), row.getString("target_no"),
                row.getString("target_path"), row.getBoolean("read_only"), row.getString("name"),
                row.getLong("category_item_id"), row.getString("category_label"),
                DocumentMapper.mapVersion(row, index), row.getObject("create_time", LocalDateTime.class),
                row.getObject("update_time", LocalDateTime.class));
    }

    record Filter(String q, Long categoryItemId, String objectType, TargetType targetType, Long targetId) {
    }
}
