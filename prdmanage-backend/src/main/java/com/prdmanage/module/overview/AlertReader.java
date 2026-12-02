package com.prdmanage.module.overview;

import static com.prdmanage.module.overview.OverviewTypes.*;

import com.prdmanage.common.PageResult;
import java.util.List;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class AlertReader {
    private static final String ORDER =
            " ORDER BY FIELD(category,'OVERDUE','DUE_THIS_WEEK','WARRANTY_90'),due_date,object_type,object_id";
    private final JdbcClient jdbc;

    AlertReader(JdbcClient jdbc) { this.jdbc = jdbc; }

    AlertResult filtered(OverviewQuery query, String scope, AlertQuery filters, OverviewQuery.Page page) {
        String type = typeFilter(query, filters.objectType());
        String health = filters.health() == null ? "" :
                """
                 AND a.project_type='RD_PROJECT'
                 AND a.object_type IN ('RD_PROJECT','RD_TASK_PACKAGE','RD_TASK')
                 AND EXISTS (SELECT 1 FROM rd_projects p WHERE p.id=a.project_id AND p.status='IN_PROGRESS')
                """;
        String base = " WHERE 1=1" + type + health;
        String owner = ownerFilter(query, filters);
        String category = categoryFilter(query, filters.category());
        AlertCounts counts = counts(query, scope, base + owner, category, filters.health() != null);
        String where = base + owner + category;
        int total = query.bind(jdbc, scope + "SELECT COUNT(*) FROM alerts a" + where).query(Integer.class).single();
        query.put("limit", page.size()).put("offset", page.offset());
        var items = rows(query, scope, where, ORDER + " LIMIT :limit OFFSET :offset");
        var options = options(query, scope, base + category);
        return new AlertResult(counts, new PageResult<>(items, total, page.num(), page.size()), options);
    }

    List<Alert> prioritized(OverviewQuery query, String scope) {
        String ranked = scope + """
                , ranked AS (
                  SELECT a.*, ROW_NUMBER() OVER (PARTITION BY category ORDER BY due_date,object_type,object_id) alert_rank
                  FROM alerts a
                )
                """;
        return materialize(query, scope, query.bind(jdbc, ranked + """
                SELECT category,object_type,object_id,code,title,project_type,project_id,project_name,
                    due_date,owner_id,device_count,overdue_days,super_overdue,priority_label,status,proposed_on,
                    expected_completion_date,required_completion_date FROM ranked WHERE alert_rank=1
                """ + ORDER).query(AlertRow.class).list());
    }

    private List<Alert> rows(OverviewQuery query, String scope, String filter, String order) {
        var results = query.bind(jdbc, scope + "SELECT a.* FROM alerts a" + filter + order)
                .query(AlertRow.class).list();
        return materialize(query, scope, results);
    }

    private List<Alert> materialize(OverviewQuery query, String scope, List<AlertRow> results) {
        if (results.isEmpty()) return List.of();
        var ownerRows = query.put("objectIds", results.stream().map(AlertRow::objectId).distinct().toList())
                .bind(jdbc, scope + """
                SELECT o.object_type,o.object_id,u.id AS user_id,u.display_name,u.user_no
                FROM owners o JOIN t_user u ON u.id=o.owner_id
                WHERE o.object_id IN (:objectIds) ORDER BY u.id
                """).query(OwnerRow.class).list();
        var grouped = ownerRows.stream().collect(java.util.stream.Collectors.groupingBy(
                row -> new Key(row.objectType(), row.objectId()),
                java.util.stream.Collectors.mapping(OwnerRow::owner, java.util.stream.Collectors.toList())));
        return results.stream().map(row -> row.alert(
                grouped.getOrDefault(new Key(row.objectType(), row.objectId()), List.of()))).toList();
    }

    private AlertCounts counts(OverviewQuery query, String scope, String base, String category, boolean health) {
        String affected = health
                ? "(SELECT COUNT(DISTINCT a.project_id) FROM alerts a" + base + category + ")"
                : "NULL";
        return query.bind(jdbc, scope + """
                SELECT COALESCE(SUM(category='OVERDUE'),0) overdue,
                  COALESCE(SUM(category='DUE_THIS_WEEK'),0) due_this_week,
                  COUNT(device_count) warranty_projects,COALESCE(SUM(device_count),0) warranty_devices,
                  %s affected_projects
                FROM alerts a
                """.formatted(affected) + base).query(CountRow.class).single().view();
    }

    private List<Owner> options(OverviewQuery query, String scope, String filters) {
        return query.bind(jdbc, scope + """
                SELECT DISTINCT u.id user_id,u.display_name,u.user_no
                FROM alerts a JOIN owners o ON o.object_type=a.object_type AND o.object_id=a.object_id
                JOIN t_user u ON u.id=o.owner_id
                """ + filters + " ORDER BY u.display_name,u.id").query(Owner.class).list();
    }

    private static String typeFilter(OverviewQuery query, ObjectType type) {
        if (type == null) return "";
        if (type == ObjectType.TASKS) return " AND a.object_type IN ('RD_TASK','INTEGRATION_TASK')";
        query.put("objectType", type.name());
        return " AND a.object_type=:objectType";
    }

    private static String ownerFilter(OverviewQuery query, AlertQuery filters) {
        if (Boolean.TRUE.equals(filters.unassigned())) {
            return " AND NOT EXISTS (SELECT 1 FROM owners o WHERE o.object_type=a.object_type AND o.object_id=a.object_id)";
        }
        if (filters.ownerId() == null) return "";
        query.put("ownerId", filters.ownerId());
        return " AND " + CockpitSql.ownerClause();
    }

    private static String categoryFilter(OverviewQuery query, Category category) {
        if (category == null || category == Category.ALL) return "";
        query.put("category", category.name());
        return " AND a.category=:category";
    }

    record AlertResult(AlertCounts counts, PageResult<Alert> page, List<Owner> owners) {}
    record CountRow(int overdue, int dueThisWeek, int warrantyProjects, int warrantyDevices, Integer affectedProjects) {
        AlertCounts view() {
            return new AlertCounts(overdue, dueThisWeek, new WarrantyCount(warrantyProjects, warrantyDevices), affectedProjects);
        }
    }
    private record Key(String objectType, long objectId) {}
    record OwnerRow(String objectType, long objectId, long userId, String displayName, String userNo) {
        Owner owner() { return new Owner(userId, displayName, userNo); }
    }
}
