package com.prdmanage.module.integration;

import static com.prdmanage.module.integration.IntegrationTypes.Project;
import static com.prdmanage.module.integration.IntegrationTypes.ProjectStatus;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import java.time.LocalDateTime;
import java.util.List;

final class IntegrationMergeTypes {
    private IntegrationMergeTypes() {}

    record MergeCandidate(long id, long version, String projectNo, String name, String oaCustomerNames,
                          ProjectStatus status, boolean archived, LocalDateTime createTime,
                          int issueCount, int deviceCount, int taskCount, int documentCount, int contactCount,
                          int presalesSupportCount) {}

    record MergeItem(@NotNull @Positive Long id, @NotNull @PositiveOrZero Long version) {}

    record ProjectMergeRequest(@NotNull @Positive Long targetProjectId,
                               @NotNull @Size(min = 2, max = 50) List<@NotNull @Valid MergeItem> items) {}

    record ProjectMergeResult(Project project, int mergedCount, int migratedIssues, int migratedDevices,
                              int migratedTasks, int migratedDocuments, int migratedContacts, int migratedPresalesSupports) {}
}
