package com.prdmanage.module.document;

import com.prdmanage.module.access.TargetType;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

final class DocumentTypes {

    record Create(@NotNull TargetType targetType, @NotNull @Positive Long targetId,
                  @NotBlank @Size(max = 200) String name, @NotNull @Positive Long categoryItemId,
                  @NotBlank @Size(max = 64) String versionNo, @NotNull @Positive Long fileId,
                  @NotBlank @Size(max = 64) String clientRequestId, @Size(max = 65535) String description) {
    }

    record Append(@NotNull @PositiveOrZero Long version, @NotBlank @Size(max = 64) String versionNo,
                  @NotNull @Positive Long fileId, @NotBlank @Size(max = 64) String clientRequestId,
                  @Size(max = 65535) String description) {
    }

    record Batch(@NotNull @Size(min = 1, max = 50) List<@Valid @NotNull Create> items) {
    }

    record Item(long id, long version, TargetType targetType, long targetId, String targetName,
                String targetNo, String targetPath, boolean readOnly, String name, long categoryItemId,
                String categoryLabel, VersionItem currentVersion, LocalDateTime createTime, LocalDateTime updateTime) {
    }

    record VersionItem(long id, String versionNo, long fileId, String originalName, String mediaType,
                       long sizeBytes, String description, long uploadedBy, String uploaderName,
                       LocalDateTime createTime) {
    }

    record WriteResult(long id, long version, VersionItem savedVersion) {
    }

    record BatchResult(List<BatchItem> items) {
    }

    enum ItemStatus { SUCCESS, FAILED }

    record BatchItem(String clientRequestId, ItemStatus status, WriteResult data, BatchError error) {
    }

    record BatchError(int status, String errorCode, String message, Map<String, ?> details) {
    }
}
