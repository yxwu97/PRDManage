package com.prdmanage.module.rd;

import static com.prdmanage.module.access.TargetType.RD_TASK;

import com.prdmanage.common.BusinessClock;
import com.prdmanage.common.CurrentUser;
import com.prdmanage.module.access.ObjectAccessService;
import com.prdmanage.module.rd.RdTypes.RdGanttGraph;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class RdGanttService {
    private final RdProjectService projects;
    private final RdGanttMapper graph;
    private final ObjectAccessService access;
    private final BusinessClock clock;

    RdGanttService(RdProjectService projects, RdGanttMapper graph, ObjectAccessService access, BusinessClock clock) {
        this.projects = projects;
        this.graph = graph;
        this.access = access;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public RdGanttGraph read(CurrentUser actor, long projectId, Long packageId) {
        var project = projects.detail(actor, projectId);
        var packages = graph.packages(projectId, packageId, access.scope(actor, RD_TASK, "t"));
        if (packageId != null && packages.isEmpty()) throw RdChecks.notFound();
        var date = clock.businessDate();
        var filter = RdTaskFilter.gantt(projectId, packageId);
        var tasks = graph.tasks(filter.query(actor, access, date, 0), date, access.scope(actor, RD_TASK, "predecessor"));
        return new RdGanttGraph(project, packages, tasks);
    }
}
