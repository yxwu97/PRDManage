package com.prdmanage.module.presales;

import com.fasterxml.jackson.annotation.JsonUnwrapped;
import com.fasterxml.jackson.databind.JsonNode;
import com.prdmanage.common.PageResult;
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

final class PresalesTypes {
    enum Workflow {
        SER01, COM04, BSAL05, SER02;

        static Workflow parse(String raw) {
            if (raw == null) return SER01;
            try {
                return valueOf(raw);
            } catch (IllegalArgumentException ex) {
                throw com.prdmanage.module.issue.IssueChecks.field("workflowType", "不支持的技术支持类型");
            }
        }
    }

    enum Status { UNASSIGNED, IN_PROGRESS, RESOLVED, CLOSED }
    enum Action { ASSIGN, RESOLVE, RETURN, CLOSE }
    enum TransitionAction { ASSIGN, RESOLVE, RETURN, CLOSE, EDIT_STATUS, BATCH_STATUS, OA_UPDATE }
    enum CompletionDateMode { TODAY, REQUIRED, EXPLICIT }
    enum HistoricalScope { SELECTED, ALL_MATCHING }
    enum Role { OWNER, REVIEWER, ASSISTANT }
    enum AttachmentPurpose { ATTACHMENT, REQUIREMENT_IMAGE, SOLUTION_IMAGE, REPORT_IMAGE }

    record Create(@NotBlank @Size(max = 200) String title, @Positive Long importanceItemId,
                  @Positive Long urgencyItemId, JsonNode rdProjectId, JsonNode integrationProjectId,
                  JsonNode productId, JsonNode deviceModelId, JsonNode softwareProductId,
                  JsonNode proposedBy, JsonNode proposedOn, JsonNode requiredCompletionDate, JsonNode expectedCompletionDate,
                  @NotBlank String requirementHtml, String solutionHtml, String reportHtml, String description,
                  List<@NotNull @Positive Long> attachmentFileIds,
                  List<@NotNull @Positive Long> requirementImageFileIds,
                  List<@NotNull @Positive Long> solutionImageFileIds,
                  List<@NotNull @Positive Long> reportImageFileIds) {}

    record Update(@NotNull @PositiveOrZero Long version, @Size(max = 200) String title,
                  JsonNode importanceItemId, JsonNode urgencyItemId,
                  JsonNode rdProjectId, JsonNode integrationProjectId, JsonNode productId,
                  JsonNode deviceModelId, JsonNode softwareProductId, JsonNode proposedBy,
                  JsonNode proposedOn, JsonNode requiredCompletionDate, JsonNode expectedCompletionDate,
                  JsonNode actualCompletionDate, JsonNode status,
                  JsonNode requirementHtml, JsonNode solutionHtml, JsonNode reportHtml, JsonNode description,
                  List<@NotNull @Valid ParticipantWrite> participants,
                  List<@NotNull @Positive Long> attachmentFileIds,
                  List<@NotNull @Positive Long> requirementImageFileIds,
                  List<@NotNull @Positive Long> solutionImageFileIds,
                  List<@NotNull @Positive Long> reportImageFileIds) {}

    record TransitionRequest(@NotNull @PositiveOrZero Long version, @NotNull Action action,
                             List<@NotNull @Valid ParticipantWrite> participants,
                             String solutionHtml, List<@NotNull @Positive Long> solutionImageFileIds,
                             JsonNode reportHtml, List<@NotNull @Positive Long> reportImageFileIds,
                             String reason) {}

    record BatchStatusRequest(@NotNull @Size(min = 1, max = 100) List<@NotNull @Valid BatchStatusItem> items,
                              @NotNull @Pattern(regexp = "CLOSED|RESOLVED") String targetStatus,
                              @NotNull @Pattern(regexp = "TODAY|REQUIRED|EXPLICIT") String completionDateMode,
                              JsonNode actualCompletionDate) {}

    record BatchStatusItem(@NotNull @Positive Long id, @NotNull @PositiveOrZero Long version) {}
    record BatchStatusResult(int changedCount, int skippedCount) {}
    record HistoricalStatusRequest(@NotBlank String cutoffDate, @NotNull HistoricalScope scope,
                                   List<@NotNull @Valid BatchStatusItem> items) {}
    record HistoricalStatusResult(int updatedCount, int skippedCount) {}
    record HistoricalCandidate(long id, String supportNo, String title, Status status, LocalDate proposedOn,
                               LocalDate actualCompletionDate, LocalDate expectedCompletionDate,
                               LocalDate requiredCompletionDate, LocalDate targetActualCompletionDate, long version) {}
    record HistoricalCandidatePage(LocalDate defaultCutoffDate, LocalDate cutoffDate,
                                   PageResult<HistoricalCandidate> page) {}
    record ParticipantWrite(@NotNull Role role, @NotNull @Positive Long userId) {}
    record OwnerRef(long userId, String displayName) {}

    record Summary(long id, String workflowType, String supportNo, String title, Status status,
                   Long importanceItemId, String importanceLabel, Long urgencyItemId, String urgencyLabel,
                   Long rdProjectId, String rdProjectNo, String rdProjectName,
                   Long integrationProjectId, String integrationProjectName, Long productId, String productName,
                   Long deviceModelId, String deviceModelName, Long softwareProductId, String softwareProductName,
                   Long proposedBy, String proposerName, LocalDate proposedOn, LocalDate requiredCompletionDate,
                   LocalDate expectedCompletionDate, LocalDate actualCompletionDate, String ownerNames,
                   LocalDateTime updateTime, long version, boolean hasOaSource, List<OwnerRef> owners) {
        Summary {
            owners = owners == null ? List.of() : List.copyOf(owners);
        }

        Summary withOwners(List<OwnerRef> people) {
            return new Summary(id, workflowType, supportNo, title, status, importanceItemId, importanceLabel, urgencyItemId, urgencyLabel,
                    rdProjectId, rdProjectNo, rdProjectName, integrationProjectId, integrationProjectName, productId, productName,
                    deviceModelId, deviceModelName, softwareProductId, softwareProductName, proposedBy, proposerName, proposedOn,
                    requiredCompletionDate, expectedCompletionDate, actualCompletionDate, ownerNames, updateTime, version, hasOaSource, people);
        }
    }

    record Detail(@JsonUnwrapped Summary summary, String requirementHtml, String solutionHtml, String reportHtml,
                  String description, Long customerId, Long assignedBy, String assignerName, LocalDate assignedOn,
                  LocalDateTime assignedAt, Long resolvedBy, String resolverName, LocalDate resolvedOn,
                  LocalDateTime resolvedAt, Long closedBy, String closerName, LocalDate closedOn,
                  List<Participant> participants, List<Attachment> attachments, List<Transition> transitions) {
        @com.fasterxml.jackson.annotation.JsonIgnore
        boolean hasOaSource() { return summary.hasOaSource(); }
    }

    record Participant(Role role, long userId, String displayName, String userNo, String departmentName, String status) {}

    record Attachment(long fileId, AttachmentPurpose purpose, String originalName,
                      String mediaType, long sizeBytes, LocalDateTime createTime) {}

    record Transition(long id, long actorId, String actorName, TransitionAction action, Status fromStatus,
                      Status toStatus, String reason, LocalDateTime createTime) {}

    record OaWrite(String supportNo, String title, Status status, Long integrationProjectId, Long customerId,
                   long proposedBy, LocalDate proposedOn, String requirementHtml, String solutionHtml,
                   String reportHtml, LocalDate actualCompletionDate, List<Long> owners, LocalDate expectedCompletionDate) {}
}
