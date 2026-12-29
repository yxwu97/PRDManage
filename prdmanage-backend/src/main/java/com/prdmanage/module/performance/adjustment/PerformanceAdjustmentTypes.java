package com.prdmanage.module.performance.adjustment;

import com.fasterxml.jackson.annotation.JsonUnwrapped;
import com.prdmanage.common.PageResult;
import com.prdmanage.module.access.TargetType;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

final class PerformanceAdjustmentTypes {
    private PerformanceAdjustmentTypes() {
    }

    enum ModuleType {
        ISSUE("t_issue", "issue_no", "title", TargetType.ISSUE),
        PRESALES_SUPPORT("t_presales_support", "support_no", "title", TargetType.PRESALES_SUPPORT),
        RD_PROJECT("t_rd_project", "project_no", "name", TargetType.RD_PROJECT),
        OTHER(null, null, null, null);

        final String table;
        final String numberColumn;
        final String nameColumn;
        final TargetType targetType;

        ModuleType(String table, String numberColumn, String nameColumn, TargetType targetType) {
            this.table = table;
            this.numberColumn = numberColumn;
            this.nameColumn = nameColumn;
            this.targetType = targetType;
        }
    }

    record ArchivePerson(long userId, String displayName, String userNo) {}

    record AdjustmentQuery(String assessmentMonth, ModuleType moduleType, Long userId, String q,
                           int pageNum, int pageSize) {
    }

    enum CandidateCategory { OVERDUE, COMPLETED, ALL }

    enum BusinessHistoryMode { HISTORICAL, CURRENT_MONTH }

    record WizardQuery(String assessmentMonth, ModuleType moduleType, long userId, CandidateCategory category,
                       String q, int pageNum, int pageSize) {
    }

    record AdjustmentKey(String assessmentMonth, ModuleType moduleType, long userId, Long businessId) {
    }

    record UserMonthAdjustments(String assessmentMonth, long userId, BigDecimal totalAdjustmentScore,
                                int totalCount, PageResult<AdjustmentRow> page) {
    }

    record WizardCandidate(long businessId, String businessNo, String businessName, List<String> ownerNames,
                           LocalDate proposedOn, String status, LocalDate requiredCompletionDate,
                           LocalDate expectedCompletionDate, LocalDate actualCompletionDate,
                           BigDecimal performanceDeduction, BigDecimal historicalAdjustmentScore,
                           int historicalAdjustmentCount, BigDecimal currentMonthAdjustmentScore,
                           Long currentMonthAdjustmentId) {
    }

    record BusinessAdjustmentHistory(BusinessHistoryMode mode, ModuleType moduleType, long businessId, String businessNo,
                                     String businessName, BigDecimal totalScore, int totalCount, int hiddenCount,
                                     List<AdjustmentRow> items) {
    }

    record AdjustmentLookup(String assessmentMonth, ModuleType moduleType, long userId, String userName, String userNo,
                            Long businessId, String businessNo, String businessName, BigDecimal performanceDeduction,
                            AdjustmentDetail existing) {
    }

    record AdjustmentWrite(String assessmentMonth, @NotNull ModuleType moduleType, @Positive Long businessId,
                           @NotNull @Positive Long userId, BigDecimal adjustmentScore, String description,
                           @PositiveOrZero Long version, List<@NotNull @Positive Long> attachmentFileIds) {
    }

    record OwnerCandidate(long userId, String displayName, String userNo, String departmentName) {
    }

    record BusinessOption(long businessId, String businessNo, String businessName, Long managerId,
                          List<OwnerCandidate> owners) {
    }

    record AdjustmentRow(long id, String assessmentMonth, long userId, String userName, String userNo,
                         ModuleType moduleType, Long businessId, String businessNo, String businessName,
                         boolean businessReadable, BigDecimal performanceDeduction, BigDecimal adjustmentScore,
                         BigDecimal scoreAfterAdjustment, String description, long adjustedBy, String adjustedByName,
                         LocalDate adjustedOn, Instant createTime, Instant updateTime, long version) {
    }

    record AdjustmentDetail(@JsonUnwrapped AdjustmentRow row, List<Attachment> attachments) {
    }

    record Attachment(long fileId, String originalName, String mediaType, long sizeBytes, String purpose) {
    }
}
