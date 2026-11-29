package com.prdmanage.module.rd;

import com.fasterxml.jackson.databind.JsonNode;
import com.prdmanage.common.CurrentUser;
import com.prdmanage.module.access.ObjectAccessService;
import com.prdmanage.module.access.TargetType;
import com.prdmanage.module.rd.RdTypes.Archive;
import com.prdmanage.module.rd.RdTypes.ProjectStatus;
import com.prdmanage.module.rd.RdTypes.ProjectType;
import java.util.Map;

record RdProjectFilter(String q, ProjectType projectType, ProjectStatus status, Archive archive,
                       Long parentId, boolean tree) {

    static RdProjectFilter fromExport(JsonNode input) {
        return new RdProjectFilter(RdQueries.text(input, "q"), RdQueries.enumValue(input, "projectType", ProjectType.class),
                RdQueries.enumValue(input, "status", ProjectStatus.class), RdQueries.enumValue(input, "archive", Archive.class),
                RdQueries.id(input, "parentId"), RdQueries.flag(input, "tree"));
    }

    RdQueries query(CurrentUser actor, ObjectAccessService access) {
        var query = new RdQueries();
        query.scope(access.scope(actor, TargetType.RD_PROJECT, "p"));
        query.where(archive == Archive.ARCHIVED ? "tree.archived=1" : "tree.archived=0");
        if (q != null && !q.isBlank()) {
            query.where("(p.name LIKE :search ESCAPE '!' OR p.project_no LIKE :search ESCAPE '!')", "search", RdQueries.like(q));
        }
        if (projectType != null) query.where("p.project_type=:type", "type", projectType.name());
        if (status != null) query.where("p.status=:status", "status", status.name());
        if (parentId != null) query.where("p.parent_id=:parent", "parent", parentId);
        if (parentId == null && tree) query.where("p.parent_id IS NULL");
        return query;
    }

    static String order(String sort) {
        return RdQueries.order(sort, Map.of("updateTime", "p.update_time", "projectNo", "p.project_no",
                "name", "p.name", "plannedEndDate", "p.planned_end_date", "status", "p.status"), "p");
    }
}
