package com.prdmanage.module.rd;

import com.prdmanage.module.performance.review.ReviewSourceLock;

import com.prdmanage.module.access.ObjectScopePolicy.SqlScope;
import com.prdmanage.module.rd.RdTypes.OwnerRef;
import com.prdmanage.module.rd.RdTypes.PredecessorRef;
import com.prdmanage.module.rd.RdTypes.Role;
import com.prdmanage.module.rd.RdTypes.Task;
import com.prdmanage.module.rd.RdTypes.TaskStatus;
import com.prdmanage.module.rd.RdTypes.TaskWrite;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Repository;

@Repository
class RdTaskMapper {
    private static final String PROJECTION = """
            SELECT t.*,CASE WHEN (%1$s) THEN p.name ELSE '' END AS project_name,
                   CASE WHEN (%1$s) THEN p.project_no ELSE '' END AS project_no,
                   CASE WHEN (%1$s) THEN pack.name END AS package_name,
                   CASE WHEN (%2$s) THEN issue.issue_no END AS source_issue_no,
                   CASE WHEN (%2$s) THEN issue.title END AS source_issue_title,
                   priority.label AS priority_label,tree.archived,
                   (SELECT GROUP_CONCAT(u.display_name ORDER BY u.id SEPARATOR '、')
                      FROM t_rd_task_participant relation JOIN t_user u ON u.id=relation.user_id
                     WHERE relation.task_id=t.id AND relation.role='OWNER') AS owner_names,
                   COALESCE(%3$s,FALSE) AS overdue,
                   COALESCE(t.status='COMPLETED' AND t.actual_end_date>t.planned_end_date,FALSE) AS completed_late
            """;
    private static final String FROM = """
            FROM t_rd_task t JOIN t_rd_project p ON p.id=t.project_id JOIN project_tree tree ON tree.id=p.id
            LEFT JOIN t_rd_task_package pack ON pack.project_id=t.project_id AND pack.id=t.package_id
            LEFT JOIN t_issue issue ON issue.id=t.source_issue_id
            LEFT JOIN t_dictionary_item priority ON priority.id=t.priority_item_id
            """;
    private static final String LOCK_PROJECTION = """
            SELECT id,project_id,package_id,source_issue_id,priority_item_id,task_no,name,
                   status,actual_start_date,actual_end_date,version,sort_order,predecessor_task_ids
            FROM t_rd_task WHERE id=:id
            """;
    private final JdbcClient jdbc;

    RdTaskMapper(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    Optional<Task> find(long id, LocalDate businessDate) {
        return find(id, businessDate, new RdQueries());
    }

    Optional<Task> find(long id, LocalDate businessDate, RdQueries query) {
        return query.bind(jdbc, RdQueries.PROJECT_TREE + projection(query) + FROM + " WHERE t.id=:id")
                .param("id", id).param("businessDate", businessDate).query(RdTaskMapper::task).optional();
    }

    Optional<LockedTask> state(long id, String mode) {
        return jdbc.sql(LOCK_PROJECTION + mode).param("id", id).query(LockedTask.class).optional();
    }

    List<Task> list(RdQueries query, String sort, long offset, int limit, LocalDate businessDate) {
        return query.bind(jdbc, listSql(query, sort) + " LIMIT :limit OFFSET :offset")
                .param("businessDate", businessDate).param("limit", limit).param("offset", offset)
                .query(RdTaskMapper::task).list();
    }

    List<Task> listAll(RdQueries query, LocalDate businessDate) {
        return query.bind(jdbc, listSql(query, RdTaskFilter.order(null, true)))
                .param("businessDate", businessDate).query(RdTaskMapper::task).list();
    }

    private static String listSql(RdQueries query, String sort) {
        return RdQueries.PROJECT_TREE + projection(query) + FROM + query.whereSql() + " ORDER BY " + sort;
    }

    private static String projection(RdQueries query) {
        return PROJECTION.formatted(query.projectVisibility(), query.sourceVisibility(), RdTaskSql.OVERDUE);
    }

    List<Task> enrich(List<Task> rows, SqlScope visibility) {
        var participants = participantsByTasks(rows.stream().map(Task::id).toList());
        var idsByTask = new HashMap<Long, List<Long>>();
        var allIds = new LinkedHashSet<Long>();
        for (Task task : rows) {
            var ids = RdTaskPredecessors.parse(task.predecessorTaskIds());
            idsByTask.put(task.id(), ids);
            allIds.addAll(ids);
        }
        var predecessors = predecessorsByTasks(allIds, visibility);
        return rows.stream().map(row -> {
            var roles = participants.getOrDefault(row.id(), Map.of());
            var references = idsByTask.get(row.id()).stream().filter(predecessors::containsKey)
                    .map(predecessors::get).toList();
            return row.withReferences(roles.getOrDefault(Role.OWNER, List.of()),
                    roles.getOrDefault(Role.ASSISTANT, List.of()), roles.getOrDefault(Role.REVIEWER, List.of()),
                    references);
        }).toList();
    }

    private Map<Long, Map<Role, List<OwnerRef>>> participantsByTasks(Collection<Long> ids) {
        if (ids.isEmpty()) return Map.of();
        Map<Long, Map<Role, List<OwnerRef>>> participants = new HashMap<>();
        jdbc.sql("""
                SELECT relation.task_id, relation.role, u.id AS user_id, u.display_name
                FROM t_rd_task_participant relation JOIN t_user u ON u.id=relation.user_id
                WHERE relation.task_id IN (:ids)
                ORDER BY relation.task_id, relation.role, u.id
                """).param("ids", ids).query((row, index) -> new TaskParticipant(row.getLong("task_id"),
                        Role.valueOf(row.getString("role")),
                        new OwnerRef(row.getLong("user_id"), row.getString("display_name"))))
                .list().forEach(row -> participants.computeIfAbsent(row.taskId(), id -> new EnumMap<>(Role.class))
                        .computeIfAbsent(row.role(), role -> new ArrayList<>()).add(row.person()));
        return participants;
    }

    private Map<Long, PredecessorRef> predecessorsByTasks(Collection<Long> ids, SqlScope visibility) {
        if (ids.isEmpty()) return Map.of();
        return jdbc.sql("""
                SELECT id,task_no,sort_order,name FROM t_rd_task predecessor
                WHERE predecessor.id IN (:ids) AND (
                """ + visibility.predicate() + ")").param("ids", ids).params(visibility.parameters())
                .query(PredecessorRef.class).list().stream().collect(Collectors.toMap(PredecessorRef::id, ref -> ref));
    }

    List<DependencyRow> dependencyRows(long projectId) {
        return jdbc.sql("""
                SELECT id,predecessor_task_ids FROM t_rd_task WHERE project_id=:project
                """).param("project", projectId).query(DependencyRow.class).list();
    }

    int nextSortOrder(long projectId) {
        int maximum = jdbc.sql("SELECT COALESCE(MAX(sort_order), 0) FROM t_rd_task WHERE project_id=:project")
                .param("project", projectId).query(Integer.class).single();
        if (maximum == Integer.MAX_VALUE) {
            throw RdChecks.field("sortOrder", "当前项目无可自动分配的顺序号，请手工指定");
        }
        return maximum + 1;
    }

    private static Task task(ResultSet row, int index) throws SQLException {
        return new Task(row.getLong("id"), row.getLong("project_id"), row.getString("project_name"),
                row.getString("project_no"), row.getObject("package_id", Long.class), row.getString("package_name"),
                row.getObject("source_issue_id", Long.class), row.getString("source_issue_no"),
                row.getString("source_issue_title"), row.getString("task_no"), row.getString("name"),
                TaskStatus.valueOf(row.getString("status")), row.getObject("priority_item_id", Long.class),
                row.getString("priority_label"), row.getString("owner_names"),
                row.getObject("planned_start_date", LocalDate.class), row.getObject("planned_end_date", LocalDate.class),
                row.getObject("actual_start_date", LocalDate.class), row.getObject("actual_end_date", LocalDate.class),
                row.getString("deliverable"), row.getString("description"),
                row.getObject("create_time", LocalDateTime.class), row.getObject("update_time", LocalDateTime.class),
                row.getLong("version"), row.getBoolean("archived"), row.getBoolean("overdue"),
                List.of(), List.of(), List.of(), row.getInt("sort_order"), row.getString("predecessor_task_ids"), List.of(),
                row.getBoolean("completed_late"));
    }

    private record TaskParticipant(long taskId, Role role, OwnerRef person) {
    }

    int count(RdQueries query) {
        return query.bind(jdbc, RdQueries.PROJECT_TREE + "SELECT COUNT(*) " + FROM + query.whereSql())
                .query(Integer.class).single();
    }

    Optional<IssueReference> lockSource(long issueId) {
        return jdbc.sql("SELECT rd_project_id FROM t_issue WHERE id=:id FOR SHARE")
                .param("id", issueId).query(IssueReference.class).optional();
    }

    long insert(long projectId, String number, TaskWrite input, TaskLinks links, TaskSchedule schedule, LocalDateTime now) {
        ReviewSourceLock.lock(jdbc);
        var key = new GeneratedKeyHolder();
        fields("""
                INSERT INTO t_rd_task(project_id,package_id,source_issue_id,priority_item_id,sort_order,
                    predecessor_task_ids,task_no,name,status,
                    planned_start_date,planned_end_date,description,create_time,update_time)
                VALUES (:project,:package,:source,:priority,:sortOrder,:predecessors,
                    :number,:name,'NOT_STARTED',:start,:end,:description,:now,:now)
                """, input, links, schedule, now).param("project", projectId).param("number", number).update(key, "id");
        return key.getKey().longValue();
    }

    void update(long id, TaskWrite input, TaskLinks links, TaskSchedule schedule, LocalDateTime now) {
        ReviewSourceLock.rd(jdbc, id);
        RdChecks.updated(fields("""
                UPDATE t_rd_task SET package_id=:package,source_issue_id=:source,priority_item_id=:priority,
                  name=:name,planned_start_date=:start,planned_end_date=:end,description=:description,
                  sort_order=:sortOrder,predecessor_task_ids=:predecessors,
                  version=version+1,update_time=:now
                WHERE id=:id AND version=:version
                """, input, links, schedule, now).param("id", id).param("version", input.version()).update());
    }

    void updateSortOrder(long id, long version, int sortOrder, LocalDateTime now) {
        ReviewSourceLock.rd(jdbc, id);
        RdChecks.updated(jdbc.sql("""
                UPDATE t_rd_task SET sort_order=:sortOrder,version=version+1,update_time=:now
                WHERE id=:id AND version=:version
                """).param("id", id).param("version", version).param("sortOrder", sortOrder).param("now", now).update());
    }

    void transition(LockedTask task, TaskStatus status, LocalDate start, LocalDate end, String deliverable,
                    LocalDateTime now) {
        ReviewSourceLock.rd(jdbc, task.id());
        RdChecks.updated(jdbc.sql("""
                UPDATE t_rd_task SET status=:status,actual_start_date=:start,actual_end_date=:end,
                    deliverable=CASE WHEN :status='COMPLETED' THEN :deliverable ELSE deliverable END,
                    update_time=:now,version=version+1 WHERE id=:id AND version=:version
                """).param("id", task.id()).param("version", task.version()).param("status", status.name())
                .param("start", start).param("end", end).param("deliverable", RdChecks.text(deliverable, "deliverable"))
                .param("now", now).update());
    }

    private JdbcClient.StatementSpec fields(String sql, TaskWrite input, TaskLinks links,
                                            TaskSchedule schedule, LocalDateTime now) {
        return jdbc.sql(sql).param("name", input.name().strip()).param("package", links.packageId())
                .param("source", links.sourceId()).param("priority", links.priorityId())
                .param("start", input.plannedStartDate()).param("end", input.plannedEndDate())
                .param("description", RdChecks.text(input.description(), "description")).param("now", now)
                .param("sortOrder", schedule.sortOrder()).param("predecessors", schedule.predecessorTaskIds());
    }

    record LockedTask(long id, long projectId, Long packageId, Long sourceIssueId, Long priorityItemId,
                      String taskNo, String name, TaskStatus status, LocalDate actualStartDate,
                      LocalDate actualEndDate, long version, int sortOrder, String predecessorTaskIds) {
    }

    record DependencyRow(long id, String predecessorTaskIds) {
    }

    record TaskSchedule(int sortOrder, String predecessorTaskIds) {
    }

    record IssueReference(Long rdProjectId) {
    }

    record TaskLinks(Long packageId, Long sourceId, Long priorityId) {
        static TaskLinks read(TaskWrite input, LockedTask prior) {
            return new TaskLinks(RdChecks.optionalId(input.packageId(), prior == null ? null : prior.packageId(), "packageId"),
                    RdChecks.optionalId(input.sourceIssueId(), prior == null ? null : prior.sourceIssueId(), "sourceIssueId"),
                    RdChecks.optionalId(input.priorityItemId(), prior == null ? null : prior.priorityItemId(), "priorityItemId"));
        }
    }
}
