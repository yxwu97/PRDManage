package com.prdmanage.module.overview;

import static com.prdmanage.module.overview.OverviewTypes.ProjectType.INTEGRATION_PROJECT;

import com.prdmanage.module.access.TargetType;
import com.prdmanage.module.overview.OverviewTypes.ProjectQuery;

final class CockpitSql {
    private CockpitSql() {}

    static String work(OverviewQuery query, ProjectQuery project) {
        return query.projects(project) + """
                , rd_tasks AS (
                  SELECT t.* FROM t_rd_task t JOIN rd_projects p ON p.id=t.project_id
                  WHERE t.status IN ('NOT_STARTED','IN_PROGRESS') AND %s
                ), integration_tasks AS (
                  SELECT t.* FROM t_integration_task t JOIN integration_projects p ON p.id=t.project_id
                  WHERE t.status IN ('NOT_STARTED','IN_PROGRESS') AND %s
                )
                """.formatted(query.scope(TargetType.RD_TASK, "t"), query.scope(TargetType.INTEGRATION_TASK, "t"));
    }

    static String warranty(OverviewQuery query, String work) {
        return work + """
                , warranty AS (
                  SELECT p.id project_id,MIN(d.warranty_expires_on) due_date,COUNT(*) device_count
                  FROM integration_projects p
                  JOIN t_installed_device d ON d.project_id=p.id
                  JOIN t_device_model model ON model.id=d.device_model_id
                  WHERE p.status='ACCEPTED' AND d.status='ACTIVE'
                    AND d.warranty_expires_on BETWEEN :day AND :day90 AND %s
                  GROUP BY p.id
                )
                """.formatted(query.scope(TargetType.DEVICE_MODEL, "model"));
    }

    static String alerts(OverviewQuery query, String scope, ProjectQuery project) {
        return scope + ", " + issueScope(query, project) + """
                , deadlines AS (
                  SELECT 'RD_PROJECT' object_type,p.id object_id,p.project_no code,p.name title,
                    'RD_PROJECT' project_type,p.id project_id,p.name project_name,
                    p.planned_end_date due_date,p.manager_id owner_id
                  FROM rd_projects p WHERE p.status<>'CLOSED' AND p.planned_end_date IS NOT NULL
                  UNION ALL
                  SELECT 'RD_TASK_PACKAGE',b.id,b.package_no,b.name,'RD_PROJECT',p.id,p.name,b.due_date,b.issued_by
                  FROM t_rd_task_package b JOIN rd_projects p ON p.id=b.project_id
                  WHERE b.due_date IS NOT NULL
                    AND EXISTS (SELECT 1 FROM rd_tasks t WHERE t.package_id=b.id AND t.project_id=p.id)
                  UNION ALL
                  SELECT 'RD_TASK',t.id,t.task_no,t.name,'RD_PROJECT',p.id,p.name,t.planned_end_date,NULL
                  FROM rd_tasks t JOIN rd_projects p ON p.id=t.project_id WHERE t.planned_end_date IS NOT NULL
                  UNION ALL
                  SELECT 'INTEGRATION_TASK',t.id,t.task_no,t.name,'INTEGRATION_PROJECT',p.id,p.name,t.planned_end_date,t.owner_id
                  FROM integration_tasks t JOIN integration_projects p ON p.id=t.project_id
                  WHERE t.planned_end_date IS NOT NULL
                ), alerts AS (
                  SELECT IF(due_date<:day,'OVERDUE','DUE_THIS_WEEK') category,d.*,
                    NULL device_count,NULL overdue_days,FALSE super_overdue
                  FROM deadlines d WHERE due_date<=:sunday
                  UNION ALL
                  SELECT 'WARRANTY_90','INTEGRATION_PROJECT',p.id,p.project_no,p.name,
                    'INTEGRATION_PROJECT',p.id,p.name,w.due_date,p.manager_id,w.device_count,NULL,FALSE
                  FROM warranty w JOIN integration_projects p ON p.id=w.project_id
                  UNION ALL
                """ + issueAlerts(project) + """
                ), owners AS (
                  SELECT a.object_type,a.object_id,a.owner_id FROM alerts a WHERE a.owner_id IS NOT NULL
                  UNION ALL
                  SELECT a.object_type,a.object_id,m.user_id FROM alerts a
                  JOIN t_rd_task_participant m ON m.task_id=a.object_id AND m.role='OWNER' WHERE a.object_type='RD_TASK'
                  UNION ALL
                  SELECT a.object_type,a.object_id,m.user_id FROM alerts a
                  JOIN t_issue_participant m ON m.issue_id=a.object_id AND m.role='OWNER' WHERE a.object_type='ISSUE'
                )
                """;
    }

    private static String issueAlerts(ProjectQuery project) {
        String rdProjects = project.projectId() == null ? "visible_rd_projects" : "rd_projects";
        String integrationProjects = project.projectId() == null ? "visible_integration_projects" : "integration_projects";
        return """
                  SELECT 'OVERDUE','ISSUE',i.id,i.issue_no,i.title,
                    CASE WHEN r.id IS NOT NULL THEN 'RD_PROJECT' WHEN p.id IS NOT NULL THEN 'INTEGRATION_PROJECT' END,
                    COALESCE(r.id,p.id),COALESCE(r.name,p.name),i.expected_completion_date,NULL,NULL,
                    DATEDIFF(:day,i.expected_completion_date),DATEDIFF(:day,i.expected_completion_date)>:superOverdueDays
                  FROM scoped_issues i
                  LEFT JOIN %s r ON r.id=i.rd_project_id
                  LEFT JOIN %s p ON p.id=i.integration_project_id
                  WHERE %s
                """.formatted(rdProjects, integrationProjects, openOverdue());
    }

    static String issueScope(OverviewQuery query, ProjectQuery project) {
        return """
                scoped_issues AS (
                  SELECT i.id,i.issue_no,i.title,i.type,i.status,i.version,i.priority_item_id,
                    i.proposed_on,i.expected_completion_date,
                    COALESCE(i.actual_completion_date,i.resolved_on,i.closed_on) completion_date,
                    COALESCE(i.actual_completion_date,i.closed_on) end_date,i.rd_project_id,i.integration_project_id
                  FROM t_issue i
                """ + issueWhere(query, project) + ")\n";
    }

    static String openOverdue() {
        return "i.status<>'CLOSED' AND i.expected_completion_date<:day";
    }

    static String issueWhere(OverviewQuery query, ProjectQuery project) {
        return projectWhere(query, project, TargetType.ISSUE);
    }

    static String presalesScope(OverviewQuery query, ProjectQuery project) {
        return """
                scoped_presales AS (
                  SELECT i.id,i.status,i.proposed_on,
                    COALESCE(i.actual_completion_date,i.resolved_on,i.closed_on) completion_date,
                    COALESCE(i.actual_completion_date,i.closed_on) end_date
                  FROM t_presales_support i
                """ + projectWhere(query, project, TargetType.PRESALES_SUPPORT) + ")\n";
    }

    private static String projectWhere(OverviewQuery query, ProjectQuery project, TargetType target) {
        String base = " WHERE " + query.scope(target, "i");
        if (project == null || project.projectId() == null) return base;
        query.put("projectId", project.projectId());
        return base + (project.projectType() == INTEGRATION_PROJECT
                ? " AND i.integration_project_id=:projectId" : " AND i.rd_project_id=:projectId");
    }

    static String ownerClause() {
        return """
                EXISTS (SELECT 1 FROM owners o WHERE o.object_type=a.object_type AND o.object_id=a.object_id
                  AND o.owner_id=:ownerId)
                """;
    }
}
