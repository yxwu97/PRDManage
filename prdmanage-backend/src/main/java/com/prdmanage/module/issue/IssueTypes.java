package com.prdmanage.module.issue;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonUnwrapped;
import com.fasterxml.jackson.databind.JsonNode;
import com.prdmanage.common.PageResult;
import com.prdmanage.module.access.OaSourcePolicy;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

final class IssueTypes {
    enum Type { REQUIREMENT, BUG }
    enum Status { UNASSIGNED, IN_PROGRESS, RESOLVED, CLOSED }
    enum Action { ASSIGN, RESOLVE, RETURN, CLOSE }
    enum TransitionAction { ASSIGN, RESOLVE, RETURN, CLOSE, EDIT_STATUS, BATCH_STATUS }
    enum CompletionDateMode { TODAY, REQUIRED, EXPLICIT }
    enum Role { OWNER, REVIEWER, ASSISTANT }
    enum AttachmentPurpose { ATTACHMENT, PROBLEM_IMAGE, SOLUTION_IMAGE }

    record Create(
            @NotNull Type type, @NotBlank @Size(max = 200) String title,
            @NotNull @Positive Long priorityItemId, @Positive Long importanceItemId,
            @Positive Long urgencyItemId, @Positive Long moduleItemId, @Positive Long rdProjectId,
            @Positive Long integrationProjectId, @Positive Long productId, @Positive Long deviceModelId,
            @Positive Long softwareProductId,
            @NotBlank String problemHtml, String reproductionSteps, String description,
            List<@NotNull @Positive Long> attachmentFileIds, List<@NotNull @Positive Long> problemImageFileIds,
            JsonNode customIntegrationType, JsonNode oaTaskType, JsonNode codeOrStructureChange,
            JsonNode operationsSelfHandling, JsonNode requiredCompletionDate, JsonNode expectedCompletionDate,
            JsonNode solutionHtml,
            List<@NotNull @Positive Long> solutionImageFileIds,
            @JsonAlias({"danh", "DANH", "workflowType", "hasOaSource", "oaSourceId"}) JsonNode oaSource) {
        void requireManualIdentity() {
            if (IssueChecks.present(oaSource) && !oaSource.isNull()) throw OaSourcePolicy.readOnly();
        }

        Create(Type type, String title, Long priorityItemId, Long importanceItemId, Long urgencyItemId,
               Long moduleItemId, Long rdProjectId, Long integrationProjectId, Long productId, Long deviceModelId,
               Long softwareProductId, String problemHtml, String reproductionSteps, String description,
               List<Long> attachmentFileIds, List<Long> problemImageFileIds) {
            this(type, title, priorityItemId, importanceItemId, urgencyItemId, moduleItemId, rdProjectId,
                    integrationProjectId, productId, deviceModelId, softwareProductId, problemHtml,
                    reproductionSteps, description, attachmentFileIds, problemImageFileIds,
                    null, null, null, null, null, null, null, null, null);
        }

        Create(Type type, String title, Long priorityItemId, Long importanceItemId, Long urgencyItemId,
               Long moduleItemId, Long rdProjectId, Long integrationProjectId, Long productId, Long deviceModelId,
               Long softwareProductId, String problemHtml, String reproductionSteps, String description,
               List<Long> attachmentFileIds, List<Long> problemImageFileIds, JsonNode customIntegrationType,
               JsonNode oaTaskType, JsonNode codeOrStructureChange, JsonNode operationsSelfHandling,
               JsonNode requiredCompletionDate, JsonNode solutionHtml, List<Long> solutionImageFileIds) {
            this(type, title, priorityItemId, importanceItemId, urgencyItemId, moduleItemId, rdProjectId,
                    integrationProjectId, productId, deviceModelId, softwareProductId, problemHtml,
                    reproductionSteps, description, attachmentFileIds, problemImageFileIds, customIntegrationType,
                    oaTaskType, codeOrStructureChange, operationsSelfHandling, requiredCompletionDate,
                    null, solutionHtml, solutionImageFileIds, null);
        }
    }

    record Update(
            @NotNull @PositiveOrZero Long version, Boolean confirmOaType, Type type, @Size(max = 200) String title,
            JsonNode priorityItemId, JsonNode importanceItemId, JsonNode urgencyItemId, JsonNode moduleItemId,
            JsonNode rdProjectId, JsonNode integrationProjectId, JsonNode productId, JsonNode deviceModelId,
            JsonNode softwareProductId, JsonNode problemHtml, JsonNode reproductionSteps, JsonNode description,
            List<@NotNull @Valid ParticipantWrite> participants, List<@NotNull @Positive Long> attachmentFileIds,
            List<@NotNull @Positive Long> problemImageFileIds, JsonNode customIntegrationType, JsonNode oaTaskType,
            JsonNode codeOrStructureChange, JsonNode operationsSelfHandling, JsonNode requiredCompletionDate,
            JsonNode expectedCompletionDate, JsonNode solutionHtml, List<@NotNull @Positive Long> solutionImageFileIds,
            JsonNode status, JsonNode actualCompletionDate, JsonNode closedOn) {
    }

    record WorkOrderFields(String customIntegrationType, String oaTaskType, String codeOrStructureChange,
                           String operationsSelfHandling, LocalDate requiredCompletionDate,
                           LocalDate expectedCompletionDate) {
        static final WorkOrderFields EMPTY = new WorkOrderFields(null, null, null, null, null, null);

        WorkOrderFields withExpectedCompletionDate(LocalDate date) {
            return new WorkOrderFields(customIntegrationType, oaTaskType, codeOrStructureChange,
                    operationsSelfHandling, requiredCompletionDate, date);
        }
    }

    record OaIdentity(String issueNo, long proposedBy, LocalDate proposedOn) {
    }

    record TransitionRequest(
            @NotNull @PositiveOrZero Long version, @NotNull Action action,
            List<@NotNull @Valid ParticipantWrite> participants, String solutionHtml,
            List<@NotNull @Positive Long> solutionImageFileIds, String reason, String verificationNote) {
    }

    record BatchStatusRequest(
            @NotNull @Size(min = 1, max = 100) List<@NotNull @Valid BatchStatusItem> items,
            @NotNull @Pattern(regexp = "CLOSED|RESOLVED") String targetStatus,
            @NotNull @Pattern(regexp = "TODAY|REQUIRED|EXPLICIT") String completionDateMode,
            JsonNode actualCompletionDate) {
    }

    record BatchStatusItem(@NotNull @Positive Long id, @NotNull @PositiveOrZero Long version) {
    }

    record BatchStatusResult(int changedCount, int skippedCount) {
    }

    enum HistoricalScope { SELECTED, ALL_MATCHING }

    record HistoricalCandidate(long id, String issueNo, String title, Status status,
                               LocalDate proposedOn, LocalDate actualCompletionDate,
                               LocalDate expectedCompletionDate, LocalDate requiredCompletionDate,
                               LocalDate targetActualCompletionDate, long version) {
    }

    record HistoricalCandidatePage(LocalDate defaultCutoffDate, LocalDate cutoffDate,
                                   PageResult<HistoricalCandidate> page) {
    }

    record HistoricalDateCandidate(long id, String issueNo, String title, Status status, LocalDate proposedOn,
                                   LocalDate closedOn, LocalDate requiredCompletionDate,
                                   LocalDate expectedCompletionDate, LocalDate actualCompletionDate,
                                   LocalDate targetExpectedCompletionDate, String expectedDateSource,
                                   LocalDate targetActualCompletionDate, String actualDateSource, long version) {
    }

    record HistoricalDateCandidatePage(LocalDate defaultCutoffDate, LocalDate cutoffDate,
                                       PageResult<HistoricalDateCandidate> page) {
    }

    record HistoricalStatusRequest(@NotBlank String cutoffDate, @NotNull HistoricalScope scope,
                                   @Size(max = 100) List<@NotNull @Valid BatchStatusItem> items) {
    }

    record HistoricalStatusResult(int updatedCount, int skippedCount) {
    }

    record PriorityUpdate(@NotNull @PositiveOrZero Long version, JsonNode priorityItemId) {
    }

    record ParticipantWrite(@NotNull Role role, @NotNull @Positive Long userId) {
    }

    record Summary(
            long id, String issueNo, String title, Type type, Status status,
            Long priorityItemId, String priorityLabel, Long importanceItemId, String importanceLabel,
            Long urgencyItemId, String urgencyLabel, Long moduleItemId, String moduleLabel, String moduleItemCode,
            Long rdProjectId, String rdProjectNo, String rdProjectName,
            Long integrationProjectId, String integrationProjectName, Long productId, String productName,
            Long deviceModelId, String deviceModelName, Long softwareProductId, String softwareProductName,
            long proposedBy, String proposerName,
            LocalDate proposedOn, LocalDate requiredCompletionDate, LocalDate expectedCompletionDate,
            LocalDate actualCompletionDate, LocalDate closedOn,
            String ownerNames, LocalDateTime updateTime, long version, List<OwnerRef> owners, boolean hasOaSource) {
        Summary withOwners(List<OwnerRef> references) {
            return new Summary(id, issueNo, title, type, status, priorityItemId, priorityLabel, importanceItemId,
                    importanceLabel, urgencyItemId, urgencyLabel, moduleItemId, moduleLabel, moduleItemCode, rdProjectId,
                    rdProjectNo, rdProjectName, integrationProjectId, integrationProjectName, productId, productName,
                    deviceModelId, deviceModelName, softwareProductId, softwareProductName, proposedBy, proposerName,
                    proposedOn, requiredCompletionDate, expectedCompletionDate, actualCompletionDate, closedOn,
                    ownerNames, updateTime, version, references, hasOaSource);
        }
    }

    record OwnerRef(long userId, String displayName) {
    }

    record Detail(
            @JsonUnwrapped Summary summary, String problemHtml, String solutionHtml, String reproductionSteps,
            String description, Long assignedBy, String assignerName, LocalDateTime assignedAt,
            Long resolvedBy, String resolverName, LocalDate resolvedOn, LocalDateTime resolvedAt,
            Long closedBy, String closerName, List<Participant> participants,
            List<Attachment> attachments, List<Transition> transitions,
            String customIntegrationType, String oaTaskType, String codeOrStructureChange, String operationsSelfHandling) {
        boolean hasOaSource() {
            return summary.hasOaSource();
        }

        LocalDate actualCompletionDate() {
            return summary.actualCompletionDate();
        }

        LocalDate closedOn() {
            return summary.closedOn();
        }
    }

    record Participant(Role role, long userId, String displayName, String userNo, String departmentName, String status) {
    }

    record Attachment(long fileId, AttachmentPurpose purpose, String originalName,
                      String mediaType, long sizeBytes, LocalDateTime createTime) {
    }

    record Transition(long id, long actorId, String actorName, TransitionAction action, Status fromStatus,
                      Status toStatus, String reason, String verificationNote, LocalDateTime createTime) {
    }
}
