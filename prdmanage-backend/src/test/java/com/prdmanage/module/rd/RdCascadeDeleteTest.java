package com.prdmanage.module.rd;

import static com.prdmanage.module.access.TargetType.RD_PROJECT;
import static com.prdmanage.module.access.TargetType.RD_TASK;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

import com.fasterxml.jackson.databind.JsonNode;
import com.prdmanage.common.ApiException;
import com.prdmanage.common.BusinessClock;
import com.prdmanage.common.CurrentUser;
import com.prdmanage.module.access.ObjectAccessService;
import com.prdmanage.module.file.FileBindingService;
import com.prdmanage.module.rd.RdProjectLocks.ProjectState;
import com.prdmanage.module.rd.RdTaskMapper.DependencyRow;
import com.prdmanage.module.rd.RdTaskMapper.LockedTask;
import com.prdmanage.module.rd.RdTaskPackageMapper.LockedPackage;
import com.prdmanage.module.rd.RdTypes.DevelopmentType;
import com.prdmanage.module.rd.RdTypes.Project;
import com.prdmanage.module.rd.RdTypes.ProjectSize;
import com.prdmanage.module.rd.RdTypes.ProjectStatus;
import com.prdmanage.module.rd.RdTypes.ProjectType;
import com.prdmanage.module.rd.RdTypes.TaskDeleteItem;
import com.prdmanage.module.rd.RdTypes.TaskStatus;
import com.prdmanage.module.system.OperationAudit;
import com.prdmanage.module.system.permission.PermissionService;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.transaction.support.TransactionTemplate;

class RdCascadeDeleteTest {
    private static final CurrentUser ADMIN = new CurrentUser(1, "admin", "管理员", true);
    private static final long PROJECT = 10L;
    private static final long TASK = 11L;
    private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 1, 8, 0);
    private final BusinessClock clock = mock(BusinessClock.class);
    private final RdCascadeDeleteMapper mapper = mock(RdCascadeDeleteMapper.class);
    private final FileBindingService files = mock(FileBindingService.class);
    private final RdCascadeDeleteService cascade = new RdCascadeDeleteService(mapper, files, clock);

    @Test
    void clearsForeignKeysBeforeDeletingTaskAndPrunesRemainingPredecessors() {
        var ids = List.of(TASK, 12L);
        when(clock.utcDateTime()).thenReturn(NOW);
        when(mapper.documents(RD_TASK, ids)).thenReturn(List.of(21L));
        when(mapper.documentFiles(List.of(21L))).thenReturn(List.of(31L));
        when(mapper.comments(RD_TASK, ids)).thenReturn(List.of(22L, 23L));
        when(mapper.commentFiles(List.of(22L, 23L))).thenReturn(List.of(32L));
        when(mapper.taskFiles(ids)).thenReturn(List.of(33L));
        when(mapper.remainingDependents(Set.of(PROJECT))).thenReturn(List.of(
                new DependencyRow(51L, "11,50,12"), new DependencyRow(52L, "12"), new DependencyRow(53L, "50")));
        cascade.deleteTaskRecords(ids, Set.of(PROJECT));
        var order = inOrder(mapper, files);
        order.verify(mapper).deleteDocumentRequests(List.of(21L));
        order.verify(mapper).clearDocumentCurrentVersions(List.of(21L));
        order.verify(mapper).deleteDocumentVersions(List.of(21L));
        order.verify(mapper).deleteDocuments(List.of(21L));
        order.verify(mapper).deleteInboxMessages(List.of(22L, 23L));
        order.verify(mapper).deleteCommentMentions(List.of(22L, 23L));
        order.verify(mapper).deleteCommentAttachments(List.of(22L, 23L));
        order.verify(mapper).flattenReplies(List.of(22L, 23L));
        order.verify(mapper).deleteComments(List.of(22L, 23L));
        order.verify(mapper).deleteTaskAttachments(ids);
        order.verify(mapper).deleteTaskParticipants(ids);
        order.verify(files).unbindRemovedFiles(Set.of(31L, 32L, 33L));
        order.verify(mapper).deleteTasks(ids);
        order.verify(mapper).replacePredecessors(51L, "50", NOW);
        order.verify(mapper).replacePredecessors(52L, "0", NOW);
        verify(mapper, never()).replacePredecessors(eq(53L), anyString(), any());
    }

    @Test
    void projectDeletionUnlinksRecordsAndAuditsCascadeCounts() {
        var projects = mock(RdProjectMapper.class);
        var locks = mock(RdProjectLocks.class);
        var audit = mock(OperationAudit.class);
        var cleanup = mock(RdCascadeDeleteService.class);
        when(locks.acquire(Set.of(PROJECT), Set.of(PROJECT), true)).thenReturn(Map.of(PROJECT, projectState()));
        when(projects.find(PROJECT)).thenReturn(Optional.of(project()));
        when(clock.utcDateTime()).thenReturn(NOW);
        when(projects.unlinkIssues(PROJECT, NOW)).thenReturn(2);
        when(projects.unlinkPresales(PROJECT, NOW)).thenReturn(1);
        when(cleanup.deleteProjectRecords(PROJECT)).thenReturn(new RdCascadeDeleteService.DeletedProjectRecords(4, 3));
        var service = new RdProjectService(projects, locks, mock(ObjectAccessService.class), null, audit, clock, cleanup, mock(PermissionService.class));
        service.delete(ADMIN, PROJECT, 0);
        var order = inOrder(locks, projects, cleanup, audit);
        order.verify(locks).acquire(Set.of(PROJECT), Set.of(PROJECT), true);
        order.verify(projects).unlinkIssues(PROJECT, NOW);
        order.verify(projects).unlinkPresales(PROJECT, NOW);
        order.verify(cleanup).deleteProjectRecords(PROJECT);
        order.verify(projects).delete(PROJECT, 0);
        var summary = ArgumentCaptor.forClass(JsonNode.class);
        order.verify(audit).record(eq(ADMIN.id()), eq(RD_PROJECT.name()), eq(PROJECT), eq("DELETE"), summary.capture());
        assertThat(summary.getValue().path("taskCount").asInt()).isEqualTo(4);
        assertThat(summary.getValue().path("unlinkedIssueCount").asInt()).isEqualTo(2);
    }

    @Test
    void oaLinksStopTheEntireProjectDeletionBeforeUnlinkingAnything() {
        var projects = mock(RdProjectMapper.class);
        var locks = mock(RdProjectLocks.class);
        var cleanup = mock(RdCascadeDeleteService.class);
        var audit = mock(OperationAudit.class);
        when(locks.acquire(Set.of(PROJECT), Set.of(PROJECT), true)).thenReturn(Map.of(PROJECT, projectState()));
        when(projects.lockOaDependencies(PROJECT)).thenReturn(true);
        var service = new RdProjectService(projects, locks, mock(ObjectAccessService.class), null, audit, clock, cleanup, mock(PermissionService.class));
        assertThatThrownBy(() -> service.delete(ADMIN, PROJECT, 0)).isInstanceOfSatisfying(ApiException.class,
                e -> assertThat(e.errorCode()).isEqualTo("DEPENDENCY_EXISTS"));
        verifyNoInteractions(cleanup, audit);
        verify(projects, never()).unlinkIssues(anyLong(), any());
        verify(projects, never()).unlinkPresales(anyLong(), any());
        verify(projects, never()).delete(anyLong(), anyLong());
    }

    @Test
    void projectWithChildrenStopsBeforeChangingRelatedRows() {
        var projects = mock(RdProjectMapper.class);
        var locks = mock(RdProjectLocks.class);
        var cleanup = mock(RdCascadeDeleteService.class);
        when(locks.acquire(Set.of(PROJECT), Set.of(PROJECT), true)).thenReturn(Map.of(PROJECT, projectState()));
        when(projects.hasChildProjects(PROJECT)).thenReturn(true);
        var service = new RdProjectService(projects, locks, mock(ObjectAccessService.class), null, null, clock, cleanup, mock(PermissionService.class));
        assertThatThrownBy(() -> service.delete(ADMIN, PROJECT, 0)).isInstanceOfSatisfying(ApiException.class,
                e -> assertThat(e.errorCode()).isEqualTo("DEPENDENCY_EXISTS"));
        verifyNoInteractions(cleanup);
        verify(projects, never()).unlinkIssues(anyLong(), any());
        verify(projects, never()).unlinkPresales(anyLong(), any());
    }

    @Test
    void packageCascadeHappensUnderProjectAndPackageLocks() {
        var packages = mock(RdTaskPackageMapper.class);
        var locks = mock(RdProjectLocks.class);
        var cleanup = mock(RdCascadeDeleteService.class);
        var audit = mock(OperationAudit.class);
        when(locks.lockProject(PROJECT, false)).thenReturn(projectState());
        when(packages.lock(PROJECT, 22L, true)).thenReturn(Optional.of(new LockedPackage(22L, 4L, null)));
        when(cleanup.deletePackageTasks(PROJECT, 22L)).thenReturn(3);
        var service = new RdTaskPackageService(packages, locks, mock(ObjectAccessService.class), null,
                audit, clock, new TransactionTemplate(), cleanup);
        service.delete(ADMIN, PROJECT, 22L, 4L);
        var order = inOrder(locks, packages, cleanup, audit);
        order.verify(locks).lockProject(PROJECT, false);
        order.verify(packages).lock(PROJECT, 22L, true);
        order.verify(cleanup).deletePackageTasks(PROJECT, 22L);
        order.verify(packages).delete(PROJECT, 22L, 4L);
        order.verify(audit).record(eq(1L), eq("RD_TASK_PACKAGE"), eq(22L), eq("DELETE"), any(JsonNode.class));
    }

    @Test
    void batchChecksEveryVersionBeforeDeletingAnyTask() {
        var tasks = mock(RdTaskMapper.class);
        var locks = mock(RdTaskLocks.class);
        var cleanup = mock(RdCascadeDeleteService.class);
        var audit = mock(OperationAudit.class);
        var first = locked(TASK, 0);
        var second = locked(12L, 0);
        when(tasks.state(TASK, "")).thenReturn(Optional.of(first));
        when(tasks.state(12L, "")).thenReturn(Optional.of(second));
        when(locks.projectsExclusive(Set.of(PROJECT))).thenReturn(Map.of(PROJECT, projectState()));
        when(locks.current(first)).thenReturn(first);
        when(locks.current(second)).thenReturn(locked(12L, 1));
        var service = new RdTaskService(tasks, null, locks, mock(ObjectAccessService.class), null, null, null,
                audit, clock, new TransactionTemplate(), null, cleanup, null, null, 7);
        var batch = List.of(new TaskDeleteItem(TASK, 0L), new TaskDeleteItem(12L, 0L));
        assertThatThrownBy(() -> service.delete(ADMIN, batch)).isInstanceOfSatisfying(ApiException.class,
                e -> assertThat(e.errorCode()).isEqualTo("VERSION_CONFLICT"));
        verifyNoInteractions(cleanup, audit);
    }

    private static ProjectState projectState() {
        return new ProjectState(PROJECT, null, null, "项目", ProjectStatus.IN_PROGRESS,
                0, null, null, null, null, false);
    }

    private static Project project() {
        return new Project(PROJECT, "RD-2026-0001", "项目", null, null, null, ProjectType.SOFTWARE,
                DevelopmentType.ITERATION, ProjectSize.MEDIUM, ProjectStatus.IN_PROGRESS, null, null,
                null, null, NOW, NOW, 0, null, null, false, false, false, false, false, 0, 0, 0, 0, 0, 0, 0, 0);
    }

    private static LockedTask locked(long id, long version) {
        return new LockedTask(id, PROJECT, null, null, null, "TK-" + id, "任务",
                TaskStatus.NOT_STARTED, null, null, version, 0, "0");
    }
}
