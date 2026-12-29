package com.prdmanage.module.rd;

import com.fasterxml.jackson.annotation.JsonUnwrapped;
import com.fasterxml.jackson.databind.JsonNode;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

public final class RdTypes {
    private RdTypes() {
    }

    public enum ProjectType { HARDWARE, SOFTWARE }
    public enum DevelopmentType { PROJECT_BASED, ITERATION, NEW_PRODUCT }
    public enum ProjectSize { MICRO, SMALL, MEDIUM, LARGE }
    public enum ProjectStatus { NOT_STARTED, IN_PROGRESS, ON_HOLD, CLOSED }
    public enum Archive { ACTIVE, ARCHIVED }
    public enum ProjectAction { START, HOLD, RESUME, CLOSE, REOPEN, ARCHIVE, RESTORE }
    public enum TaskStatus { NOT_STARTED, IN_PROGRESS, ON_HOLD, COMPLETED, CANCELLED }
    public enum TaskAction { START, HOLD, RESUME, COMPLETE, CANCEL }
    public enum Role { OWNER, REVIEWER, ASSISTANT }

    public record ProjectWrite(@Size(max = 64) String projectNo, @NotBlank @Size(max = 120) String name,
                               @Positive Long parentId, JsonNode managerId, @NotNull ProjectType projectType,
                               @NotNull DevelopmentType developmentType, @NotNull ProjectSize projectSize,
                               LocalDate plannedEndDate, String description,
                               @PositiveOrZero Long version) {
    }

    public record ProjectMove(@Positive Long parentId, @NotNull @PositiveOrZero Long version) {
    }

    public record ProjectTransition(@NotNull ProjectAction action, @NotNull @PositiveOrZero Long version) {
    }

    public record Project(long id, String projectNo, String name, Long parentId, Long managerId, String managerName,
                          ProjectType projectType, DevelopmentType developmentType, ProjectSize projectSize,
                          ProjectStatus status, LocalDate startDate, LocalDate plannedEndDate, LocalDate actualEndDate,
                          String description, LocalDateTime createTime, LocalDateTime updateTime, long version,
                          LocalDateTime archivedAt, Long archivedBy, boolean archived, boolean hasChildren,
                          boolean canRestore, boolean canReopen, boolean startedLate, int taskCount, int completedCount,
                          int uncompletedCount, int overdueCount, int notStartedCount, int inProgressCount,
                          int onHoldCount, int cancelledCount) {
    }

    public record MemberWrite(@Positive Long userId, @Size(max = 120) String responsibility,
                              String description) {
    }

    public record Member(long userId, String userNo, String displayName, String departmentName, String status,
                         String responsibility, String description, LocalDateTime createTime, LocalDateTime updateTime,
                         int taskCount, int notStartedCount, int inProgressCount, int onHoldCount, int completedCount,
                         int overdueCount) {
    }

    public record PackageWrite(@NotBlank @Size(max = 120) String name, String sourceDescription,
                               LocalDate dueDate, String description,
                               @PositiveOrZero Long version) {
    }

    public record TaskPackage(long id, long projectId, String packageNo, String name, String sourceDescription,
                              long issuedBy, String issuedByName, LocalDate issuedOn, LocalDate dueDate,
                              String description, LocalDateTime createTime, LocalDateTime updateTime, long version,
                              int taskCount, int notStartedCount, int inProgressCount, int completedCount,
                              int cancelledCount, String projectName, String projectNo, boolean archived,
                              int onHoldCount, int uncompletedCount) {
    }

    public record ParticipantWrite(@NotNull Role role, @NotNull @Positive Long userId) {
    }

    public record Participant(Role role, long userId, String displayName, String userNo, String departmentName,
                              String status) {
    }

    public record TaskWrite(@NotBlank @Size(max = 120) String name, JsonNode packageId, JsonNode sourceIssueId,
                            JsonNode priorityItemId, LocalDate plannedStartDate, LocalDate plannedEndDate,
                            String description,
                            List<@Valid @NotNull ParticipantWrite> participants,
                            List<@NotNull @Positive Long> attachmentFileIds,
                            @PositiveOrZero Long version, @PositiveOrZero Integer sortOrder,
                            String predecessorTaskIds) {
    }

    public record TaskTransition(@NotNull TaskAction action, @NotNull @PositiveOrZero Long version,
                                 String deliverable) {
    }

    public record OwnerRef(long userId, String displayName) {
    }

    public record PredecessorRef(long id, String taskNo, int sortOrder, String name) {
    }

    public record SortOrderWrite(@NotNull @PositiveOrZero Integer sortOrder,
                                 @NotNull @PositiveOrZero Long version) {
    }

    public record TaskDeleteItem(@NotNull @Positive Long id, @NotNull @PositiveOrZero Long version) {
    }

    public record TaskBatchDelete(@NotNull @Size(min = 1, max = 100) List<@Valid @NotNull TaskDeleteItem> items) {
    }

    public record BatchDeleteResult(int deletedCount) {
    }

    public enum HistoricalDateScope { SELECTED, ALL_MATCHING }

    public record TaskHistoricalDateItem(@NotNull @Positive Long id, @NotNull @PositiveOrZero Long version) {
    }

    public record TaskHistoricalDateWrite(@NotNull HistoricalDateScope scope,
                                          @Size(max = 100) List<@Valid @NotNull TaskHistoricalDateItem> items,
                                          boolean confirmAll) {
    }

    public record TaskHistoricalDateCandidate(long id, String taskNo, String name, long projectId,
                                              String projectNo, String projectName, LocalDate plannedEndDate,
                                              LocalDate actualEndDate, LocalDate targetActualEndDate, long version) {
    }

    public record TaskHistoricalDateResult(int updatedCount, int skippedCount) {
    }

    public record RdGanttGraph(Project project, List<TaskPackage> packages, List<Task> tasks) {
    }

    public record UnpackagedTaskSummary(int taskCount, int completedCount, int uncompletedCount) {
    }

    public record ActiveTaskSummary(int activeProjectCount, int activeTaskCount, int completedTaskCount,
                                    int uncompletedTaskCount, int overdueTaskCount) {
    }

    public record Task(long id, long projectId, String projectName, String projectNo, Long packageId,
                       String packageName, Long sourceIssueId, String sourceIssueNo, String sourceIssueTitle,
                       String taskNo, String name, TaskStatus status, Long priorityItemId, String priorityLabel, String ownerNames,
                       LocalDate plannedStartDate, LocalDate plannedEndDate, LocalDate actualStartDate,
                       LocalDate actualEndDate, String deliverable, String description, LocalDateTime createTime,
                       LocalDateTime updateTime, long version, boolean archived, boolean overdue,
                       List<OwnerRef> owners, List<OwnerRef> assistants, List<OwnerRef> reviewers,
                       int sortOrder, String predecessorTaskIds, List<PredecessorRef> predecessors,
                       boolean completedLate) {
        Task withReferences(List<OwnerRef> owners, List<OwnerRef> assistants, List<OwnerRef> reviewers,
                            List<PredecessorRef> predecessors) {
            return new Task(id, projectId, projectName, projectNo, packageId, packageName, sourceIssueId,
                    sourceIssueNo, sourceIssueTitle, taskNo, name, status, priorityItemId, priorityLabel,
                    ownerNames, plannedStartDate, plannedEndDate, actualStartDate, actualEndDate,
                    deliverable, description, createTime, updateTime, version, archived, overdue,
                    List.copyOf(owners), List.copyOf(assistants), List.copyOf(reviewers), sortOrder,
                    predecessorTaskIds, List.copyOf(predecessors), completedLate);
        }
    }

    public record Attachment(long fileId, String originalName, String mediaType, long sizeBytes,
                             LocalDateTime createTime) {
    }

    public record TaskDetail(@JsonUnwrapped Task task, List<Participant> participants, List<Attachment> attachments) {
    }
}
