package com.prdmanage.module.integration;

import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import org.hibernate.validator.constraints.CodePointLength;

final class IntegrationTypes {
    private IntegrationTypes() {}

    enum ProjectType { LIBRARY, ARCHIVE, FIXED_ASSET, OTHER }
    enum ProjectStatus { NOT_STARTED, IN_PROGRESS, ACCEPTED, TERMINATED }
    enum Archive { ACTIVE, ARCHIVED }
    enum ProjectAction { START, TERMINATE, ARCHIVE, RESTORE }
    enum DeviceStatus { ACTIVE, DISABLED }
    enum WarrantyUnit { DAY, MONTH, YEAR }
    enum TaskStatus { NOT_STARTED, IN_PROGRESS, COMPLETED, CANCELLED }
    enum TaskAction { START, COMPLETE, CANCEL }

    record ProjectFilter(String q, ProjectStatus status, ProjectType projectType, String partnerName,
                         String province, String city, Archive archive) {}

    record Project(long id, String projectNo, String name, String oaCustomerNames,
                   Long customerTypeItemId, String customerTypeLabel,
                   ProjectType projectType, String partnerName, String province, String city, String address,
                   BigDecimal longitude, BigDecimal latitude, Long managerId, String managerName,
                   ProjectStatus status, LocalDate acceptedOn, String description, long version,
                   boolean archived, LocalDateTime archivedAt, Long archivedBy,
                   LocalDateTime createTime, LocalDateTime updateTime) {}

    record ProjectWrite(@NotBlank String name, @CodePointLength(max=12000) String oaCustomerNames,
                        @NotNull @Positive Long customerTypeItemId, @NotNull ProjectType projectType,
                        @Size(max=120) String partnerName, @Size(max=40) String province, @Size(max=40) String city,
                        @Size(max=255) String address,
                        @DecimalMin("-180") @DecimalMax("180") @Digits(integer=3, fraction=7) BigDecimal longitude,
                        @DecimalMin("-90") @DecimalMax("90") @Digits(integer=2, fraction=7) BigDecimal latitude,
                        @Positive Long managerId, @Size(max=12000) String description, @PositiveOrZero Long version) {
        ProjectWrite(String name, Long customerTypeItemId, ProjectType projectType, String partnerName,
                     String province, String city, String address, BigDecimal longitude, BigDecimal latitude,
                     Long managerId, String description, Long version) {
            this(name, null, customerTypeItemId, projectType, partnerName, province, city, address,
                    longitude, latitude, managerId, description, version);
        }
    }
    record ProjectTransition(@NotNull ProjectAction action, @NotNull @PositiveOrZero Long version) {}
    record Acceptance(@NotNull LocalDate acceptedOn, @NotNull @PositiveOrZero Long version) {}
    record AcceptanceResult(Project project, int calculatedCount, int pendingCount) {}
    record IssueLink(long id, String issueNo, String title, String type, String status, LocalDateTime updateTime) {}

    record Contact(long id, long projectId, String name, String jobTitle, String departmentName,
                   String phone, String email, String officeAddress, String description, long version,
                   LocalDateTime createTime, LocalDateTime updateTime) {}
    record ContactWrite(@NotBlank @Size(max=120) String name, @Size(max=100) String jobTitle,
                        @Size(max=100) String departmentName, @Size(max=32) String phone,
                        @Email @Size(max=254) String email, @Size(max=255) String officeAddress,
                        @Size(max=12000) String description, @PositiveOrZero Long version) {}

    record DeviceFilter(String q, @Positive Long deviceModelId, String serialNo, DeviceStatus status,
                        LocalDate warrantyFrom, LocalDate warrantyTo) {}
    record InstalledDevice(long id, long projectId, String projectName, long deviceModelId, String modelName,
                           String modelNo, String name, String location, String customization, LocalDate installedOn,
                           String serialNo, List<String> ipAddresses, DeviceStatus status, Integer warrantyDuration,
                           WarrantyUnit warrantyUnit, String warrantyRuleSource, LocalDate warrantyExpiresOn,
                           boolean warrantyPending, String description, long version, LocalDateTime createTime,
                           LocalDateTime updateTime) {}
    record DeviceRow(long id, long projectId, String projectName, long deviceModelId, String modelName,
                     String modelNo, String name, String location, String customization, LocalDate installedOn,
                     String serialNo, String ipJson, DeviceStatus status, Integer warrantyDuration,
                     WarrantyUnit warrantyUnit, String warrantyRuleSource, LocalDate warrantyExpiresOn,
                     String description, long version, LocalDateTime createTime, LocalDateTime updateTime) {
        InstalledDevice device(List<String> addresses) {
            return new InstalledDevice(id, projectId, projectName, deviceModelId, modelName, modelNo, name,
                    location, customization, installedOn, serialNo, addresses, status, warrantyDuration,
                    warrantyUnit, warrantyRuleSource, warrantyExpiresOn, warrantyExpiresOn == null, description,
                    version, createTime, updateTime);
        }
    }
    record DeviceWrite(@NotNull @Positive Long deviceModelId, @NotBlank @Size(max=120) String name,
                       @Size(max=255) String location, @Size(max=12000) String customization,
                       LocalDate installedOn, @Size(max=100) String serialNo,
                       @Size(max=4096) String ipAddresses, @NotNull DeviceStatus status,
                       @Positive Integer warrantyDuration, WarrantyUnit warrantyUnit,
                       @Size(max=64) String warrantyRuleSource, @Size(max=12000) String description,
                       @PositiveOrZero Long version) {}

    record TaskFilter(@Positive Long projectId, @Positive Long ownerId, TaskStatus status,
                      LocalDate plannedEndBefore, String q) {}
    record Task(long id, long projectId, String projectName, String projectNo, String taskNo, String name,
                Long ownerId, String ownerName, TaskStatus status, LocalDate plannedStartDate,
                LocalDate plannedEndDate, LocalDate actualStartDate, LocalDate actualEndDate, String deliverable,
                String description, long version, boolean archived, boolean overdue, LocalDateTime createTime,
                LocalDateTime updateTime) {}
    record Attachment(long fileId, String originalName, String mediaType, long sizeBytes) {}
    record TaskDetail(@com.fasterxml.jackson.annotation.JsonUnwrapped Task task, List<Attachment> attachments) {}
    record TaskWrite(@NotBlank @Size(max=64) String taskNo, @NotBlank @Size(max=120) String name,
                     @Positive Long ownerId, LocalDate plannedStartDate, LocalDate plannedEndDate,
                     @Size(max=12000) String description, @Size(max=100) List<@NotNull @Positive Long> attachmentFileIds,
                     @PositiveOrZero Long version) {}
    record TaskTransition(@NotNull TaskAction action, @NotNull @PositiveOrZero Long version,
                          @Size(max=12000) String deliverable) {}
}
