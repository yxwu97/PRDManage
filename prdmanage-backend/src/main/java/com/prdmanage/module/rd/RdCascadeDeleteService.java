package com.prdmanage.module.rd;

import static com.prdmanage.module.access.TargetType.RD_PROJECT;
import static com.prdmanage.module.access.TargetType.RD_TASK;

import com.prdmanage.common.BusinessClock;
import com.prdmanage.module.access.TargetType;
import com.prdmanage.module.file.FileBindingService;
import java.util.Collection;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
class RdCascadeDeleteService {
    private final RdCascadeDeleteMapper mapper;
    private final FileBindingService files;
    private final BusinessClock clock;

    RdCascadeDeleteService(RdCascadeDeleteMapper mapper, FileBindingService files, BusinessClock clock) {
        this.mapper = mapper;
        this.files = files;
        this.clock = clock;
    }

    /** The caller holds the project's exclusive lock. */
    @Transactional(propagation = Propagation.MANDATORY)
    public DeletedProjectRecords deleteProjectRecords(long projectId) {
        List<Long> tasks = mapper.lockTasks(projectId, null);
        deleteTaskRecords(tasks, Set.of(projectId));
        int packageCount = mapper.deleteProjectPackages(projectId);
        mapper.deleteProjectMembers(projectId);
        files.unbindRemovedFiles(deleteCollaboration(RD_PROJECT, List.of(projectId)));
        return new DeletedProjectRecords(tasks.size(), packageCount);
    }

    /** The caller holds the project's and the package's exclusive locks. */
    @Transactional(propagation = Propagation.MANDATORY)
    public int deletePackageTasks(long projectId, long packageId) {
        List<Long> tasks = mapper.lockTasks(projectId, packageId);
        deleteTaskRecords(tasks, Set.of(projectId));
        return tasks.size();
    }

    /** The caller holds all relevant project and task locks. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void deleteTaskRecords(Collection<Long> taskIds, Set<Long> projectIds) {
        if (taskIds.isEmpty()) return;
        var releasedFiles = deleteCollaboration(RD_TASK, taskIds);
        releasedFiles.addAll(mapper.taskFiles(taskIds));
        mapper.deleteTaskAttachments(taskIds);
        mapper.deleteTaskParticipants(taskIds);
        files.unbindRemovedFiles(releasedFiles);
        mapper.deleteTasks(taskIds);
        removePredecessors(Set.copyOf(taskIds), projectIds);
    }

    private Set<Long> deleteCollaboration(TargetType type, Collection<Long> targets) {
        Set<Long> fileIds = new TreeSet<>();
        deleteDocuments(type, targets, fileIds);
        deleteComments(type, targets, fileIds);
        return fileIds;
    }

    private void deleteDocuments(TargetType type, Collection<Long> targets, Set<Long> fileIds) {
        var documents = mapper.documents(type, targets);
        if (documents.isEmpty()) return;
        fileIds.addAll(mapper.documentFiles(documents));
        mapper.deleteDocumentRequests(documents);
        mapper.clearDocumentCurrentVersions(documents);
        mapper.deleteDocumentVersions(documents);
        mapper.deleteDocuments(documents);
    }

    private void deleteComments(TargetType type, Collection<Long> targets, Set<Long> fileIds) {
        var comments = mapper.comments(type, targets);
        if (comments.isEmpty()) return;
        fileIds.addAll(mapper.commentFiles(comments));
        mapper.deleteInboxMessages(comments);
        mapper.deleteCommentMentions(comments);
        mapper.deleteCommentAttachments(comments);
        mapper.flattenReplies(comments);
        mapper.deleteComments(comments);
    }

    private void removePredecessors(Set<Long> taskIds, Set<Long> projectIds) {
        var now = clock.utcDateTime();
        for (var dependent : mapper.remainingDependents(projectIds)) {
            var old = RdTaskPredecessors.parse(dependent.predecessorTaskIds());
            var updated = old.stream().filter(id -> !taskIds.contains(id)).toList();
            if (updated.size() != old.size()) {
                mapper.replacePredecessors(dependent.id(), RdTaskPredecessors.encode(updated), now);
            }
        }
    }

    record DeletedProjectRecords(int taskCount, int packageCount) {
    }
}
