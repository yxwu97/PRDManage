package com.prdmanage.module.system.role;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import java.time.LocalDateTime;
import java.util.List;

public final class RoleTypes {

    public static final String SYS_ADMIN = "SYS_ADMIN";
    public static final String RD_ENGINEER = "RD_ENGINEER";
    public static final String COLLABORATOR = "COLLABORATOR";

    private RoleTypes() {
    }

    public record Role(long id, String roleCode, String name, String roleSource, String description, int sortOrder,
                       String status, long version, LocalDateTime createTime, LocalDateTime updateTime,
                       int directUserCount, int departmentCount) {
        public boolean builtin() {
            return "BUILTIN".equals(roleSource);
        }

        public boolean systemAdministrator() {
            return SYS_ADMIN.equals(roleCode);
        }
    }

    public record RoleOption(long id, String roleCode, String name, String roleSource, String status) {
    }

    public record RoleWrite(@NotBlank @Size(max = 64) String roleCode, @NotBlank @Size(max = 120) String name,
                            @Size(max = 4000) String description, Integer sortOrder, @PositiveOrZero Long version) {
    }

    public record RoleMembers(@NotNull @PositiveOrZero Long version,
                              @NotNull List<@NotNull @Positive Long> departmentIds,
                              @NotNull List<@NotNull @Positive Long> userIds) {
    }

    public record RoleVersion(@NotNull @PositiveOrZero Long version) {
    }

    record RoleFilter(String pattern, String source, String status) {
    }
}
