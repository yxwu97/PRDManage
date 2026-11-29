package com.prdmanage.module.catalog;

import com.prdmanage.module.access.TargetType;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import java.time.LocalDateTime;

final class CatalogTypes {

    private CatalogTypes() {}

    enum ProductType {
        HARDWARE("t_product", TargetType.HARDWARE_PRODUCT),
        SOFTWARE("t_software_product", TargetType.SOFTWARE_PRODUCT);

        final String table;
        final TargetType target;
        ProductType(String table, TargetType target) {
            this.table = table;
            this.target = target;
        }
    }

    enum Status { ACTIVE, DISABLED }
    enum SoftwareType { EMBEDDED, PLATFORM, INTEGRATION_SERVICE }
    enum ModelStatus { UNRELEASED, ON_SALE, END_OF_PRODUCTION, OFF_SALE }

    record ProductFilters(String q, ProductType productType, SoftwareType softwareType, Status status) {}

    record Product(long id, ProductType productType, String productNo, String name, Status status,
                   SoftwareType softwareType, Long maintainerId, String maintainerName, String description,
                   String techArchitecture, Long currentVersionId, String currentVersionNo, LocalDate releasedOn,
                   long version, LocalDateTime createTime, LocalDateTime updateTime) {}

    record ProductWrite(@NotBlank @Size(max = 120) String name,
                        @NotNull Status status, SoftwareType softwareType, @Positive Long maintainerId,
                        @Size(max = 12000) String description, @Size(max = 12000) String techArchitecture,
                        @PositiveOrZero Long version) {}

    record SoftwareVersion(long id, long softwareProductId, String versionNo, LocalDate releasedOn, String changes,
                           String importantNotice, String databaseRequirement, String description,
                           long version, LocalDateTime createTime, LocalDateTime updateTime) {}

    record VersionWrite(@NotBlank @Size(max = 64) String versionNo, LocalDate releasedOn,
                        @Size(max = 12000) String changes, @Size(max = 12000) String importantNotice,
                        @Size(max = 255) String databaseRequirement, @Size(max = 12000) String description,
                        @PositiveOrZero Long version) {}

    record PublishVersion(@NotNull @PositiveOrZero Long version, @NotNull LocalDate releasedOn) {}

    record DeviceFilters(String q, @Positive Long productId, @Positive Long softwareProductId, ModelStatus status) {}

    record Device(long id, long productId, String productNo, String productName, String name, String modelNo,
                  String internalModelNo, ModelStatus status, LocalDate releasedOn, LocalDate discontinuedOn,
                  Long thumbnailImageId, Long thumbnailFileId, Long maintainerId, String maintainerName,
                  String description, long version, LocalDateTime createTime, LocalDateTime updateTime) {}

    record DeviceWrite(@NotNull @Positive Long productId, @NotBlank @Size(max = 120) String name,
                       @NotBlank @Size(max = 100) String modelNo, @Size(max = 100) String internalModelNo,
                       @NotNull ModelStatus status, LocalDate releasedOn, LocalDate discontinuedOn,
                       @Positive Long maintainerId, @Size(max = 12000) String description,
                       @PositiveOrZero Long version) {}

    record Image(long id, long fileId, int sortOrder, int widthPx, int heightPx, String originalName,
                 String mediaType, long sizeBytes, LocalDateTime createTime) {}

    record AddImage(@NotNull @Positive Long fileId, int sortOrder, @NotNull @PositiveOrZero Long version) {}

    record SortImage(int sortOrder, @NotNull @PositiveOrZero Long version) {}

    record Thumbnail(@Positive Long imageId, @NotNull @PositiveOrZero Long version) {}

    record Compatibility(long softwareVersionId, long softwareProductId, String softwareProductName,
                         String versionNo, LocalDate releasedOn, String description) {}

    record CompatibilityWrite(@Size(max = 12000) String description) {}

    record IssueLink(long id, String issueNo, String title, String type, String status, LocalDateTime updateTime) {}

    record InstalledDevice(long id, long projectId, String projectName, String name, String location,
                           String serialNo, String status, LocalDate warrantyExpiresOn) {}
}
