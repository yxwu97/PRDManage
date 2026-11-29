package com.prdmanage.module.rd;

import com.fasterxml.jackson.databind.JsonNode;
import com.prdmanage.common.CurrentUser;
import com.prdmanage.module.access.ObjectAccessService;
import com.prdmanage.module.access.TargetType;
import com.prdmanage.module.rd.RdTypes.TaskStatus;
import java.time.LocalDate;
import java.util.Map;

record RdTaskFilter(String q, Long projectId, Long packageId, Long ownerId, TaskStatus status,
                    LocalDate plannedEndBefore, boolean mine, boolean includeArchived) {

    static RdTaskFilter fromExport(JsonNode input) {
        return new RdTaskFilter(RdQueries.text(input, "q"), RdQueries.id(input, "projectId"),
                RdQueries.id(input, "packageId"), RdQueries.id(input, "ownerId"),
                RdQueries.enumValue(input, "status", TaskStatus.class), RdQueries.date(input, "plannedEndBefore"),
                true, false);
    }

    RdQueries query(CurrentUser actor, ObjectAccessService access) {
        var query = new RdQueries();
        query.scope(access.scope(actor, TargetType.RD_TASK, "t"));
        query.scope(access.scope(actor, TargetType.RD_PROJECT, "p"));
        if (!includeArchived) query.where("tree.archived=0");
        if (q != null && !q.isBlank()) {
            query.where("(t.name LIKE :search ESCAPE '!' OR t.task_no LIKE :search ESCAPE '!')", "search", RdQueries.like(q));
        }
        if (projectId != null) query.where("t.project_id=:project", "project", projectId);
        if (packageId != null) query.where("t.package_id=:package", "package", packageId);
        if (status != null) query.where("t.status=:status", "status", status.name());
        if (plannedEndBefore != null) query.where("t.planned_end_date<:before", "before", plannedEndBefore);
        if (ownerId != null) {
            query.where("""
                    EXISTS(SELECT 1 FROM t_rd_task_participant owner
                    WHERE owner.task_id=t.id AND owner.user_id=:owner AND owner.role='OWNER')
                    """, "owner", ownerId);
        }
        if (mine && actor != null) {
            query.where("""
                    EXISTS(SELECT 1 FROM t_rd_task_participant participant
                    WHERE participant.task_id=t.id AND participant.user_id=:currentUser)
                    """, "currentUser", actor.id());
        }
        return query;
    }

    static String order(String sort) {
        return RdQueries.order(sort, Map.of("updateTime", "t.update_time", "taskNo", "t.task_no", "name", "t.name",
                "plannedEndDate", "t.planned_end_date", "plannedStartDate", "t.planned_start_date",
                "status", "t.status"), "t");
    }
}
