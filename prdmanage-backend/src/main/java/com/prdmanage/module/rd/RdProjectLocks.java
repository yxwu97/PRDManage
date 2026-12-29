package com.prdmanage.module.rd;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class RdProjectLocks {
    private final JdbcClient jdbc;

    RdProjectLocks(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public Map<Long, ProjectState> lockIssueProjects(Collection<Long> projectIds) {
        return acquire(projectIds, Set.copyOf(projectIds), false);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public ProjectState lockIssueProject(long projectId) {
        return acquire(Set.of(projectId), Set.of(), false).get(projectId);
    }

    /** Write lock for the project, with optional exclusive tree protection. */
    @Transactional(propagation = Propagation.MANDATORY)
    public ProjectState lockProject(long projectId, boolean exclusiveTree) {
        return acquire(Set.of(projectId), Set.of(projectId), exclusiveTree).get(projectId);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void lockProjectTreeForImport() {
        guard(true);
    }

    Map<Long, ProjectState> acquire(Collection<Long> targets, Set<Long> exclusive, boolean treeWrite) {
        guard(treeWrite);
        Map<Long, PathNode> paths = new HashMap<>();
        for (long target : targets) {
            addPath(paths, target);
        }
        Map<Long, ProjectState> locked = new HashMap<>();
        for (long projectId : new TreeSet<>(paths.keySet())) {
            locked.put(projectId, read(projectId, exclusive.contains(projectId)));
        }
        Map<Long, ProjectState> result = new HashMap<>();
        locked.forEach((id, state) -> result.put(id, effective(state, locked)));
        return Map.copyOf(result);
    }

    void guard(boolean treeWrite) {
        jdbc.sql("SELECT tree_key FROM t_tree_guard WHERE tree_key='RD_PROJECT' " +
                        (treeWrite ? "FOR UPDATE" : "FOR SHARE")).query(String.class).single();
    }

    Long parentId(long projectId) {
        return jdbc.sql("SELECT id,parent_id FROM t_rd_project WHERE id=:id").param("id", projectId)
                .query(PathNode.class).optional().orElseThrow(RdChecks::notFound).parentId();
    }

    private void addPath(Map<Long, PathNode> path, long target) {
        Set<Long> visited = new HashSet<>();
        Long cursor = target;
        while (cursor != null) {
            if (!visited.add(cursor)) {
                throw new IllegalStateException("研发项目数据已形成环路");
            }
            if (path.containsKey(cursor)) {
                break;
            }
            var row = jdbc.sql("SELECT id,parent_id FROM t_rd_project WHERE id=:id")
                    .param("id", cursor).query(PathNode.class).optional().orElseThrow(RdChecks::notFound);
            path.put(row.id(), row);
            cursor = row.parentId();
        }
    }

    private ProjectState read(long projectId, boolean update) {
        return jdbc.sql("""
                SELECT id,parent_id,manager_id,name,status,version,start_date,actual_end_date,
                       archived_at,archived_by,FALSE AS archived
                FROM t_rd_project WHERE id=:id
                """ + (update ? " FOR UPDATE" : " FOR SHARE"))
                .param("id", projectId).query(ProjectState.class).optional().orElseThrow(RdChecks::notFound);
    }

    private static ProjectState effective(ProjectState state, Map<Long, ProjectState> locked) {
        boolean archived = state.archivedAt() != null;
        for (Long parent = state.parentId(); parent != null && !archived; parent = locked.get(parent).parentId()) {
            archived = locked.get(parent).archivedAt() != null;
        }
        return new ProjectState(state.id(), state.parentId(), state.managerId(), state.name(), state.status(),
                state.version(), state.startDate(), state.actualEndDate(), state.archivedAt(), state.archivedBy(),
                archived);
    }

    private record PathNode(long id, Long parentId) {
    }

    public record ProjectState(long id, Long parentId, Long managerId, String name, RdTypes.ProjectStatus status,
                               long version, LocalDate startDate, LocalDate actualEndDate, LocalDateTime archivedAt,
                               Long archivedBy, boolean archived) {

        public void requireUsable() {
            requireUnarchived();
            if (status == RdTypes.ProjectStatus.CLOSED) {
                throw RdChecks.conflict("已关闭项目只读");
            }
        }

        void requireReopenable(Map<Long, ProjectState> locked) {
            requireUnarchived();
            if (status != RdTypes.ProjectStatus.CLOSED) {
                throw RdChecks.conflict("只有已完成项目可以恢复开发");
            }
            for (Long parent = parentId; parent != null; parent = locked.get(parent).parentId()) {
                if (locked.get(parent).status() == RdTypes.ProjectStatus.CLOSED) {
                    throw RdChecks.dependency("请先恢复已完成的上级项目");
                }
            }
        }

        void requireUnarchived() {
            if (archived) {
                throw new com.prdmanage.common.ApiException(org.springframework.http.HttpStatus.CONFLICT,
                        "OBJECT_ARCHIVED", "归档项目只读");
            }
        }
    }
}
