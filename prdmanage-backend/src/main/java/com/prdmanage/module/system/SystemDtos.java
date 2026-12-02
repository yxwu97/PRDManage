package com.prdmanage.module.system;

import com.prdmanage.module.system.permission.PermissionService.MatrixRow;
import com.prdmanage.module.system.role.RoleTypes.RoleOption;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

public final class SystemDtos {

    private SystemDtos() {
    }

    public record DepartmentWrite(
            @Positive Long parentId, @NotBlank @Size(max = 64) String deptNo,
            @NotBlank @Size(max = 120) String name, @Positive Long leaderId,
            @NotBlank @Size(max = 16) String status, @Size(max = 10000) String description,
            Integer sortOrder, @PositiveOrZero Long version, List<@NotNull @Positive Long> roleIds) {
    }

    public record Department(long id, Long parentId, String deptNo, String name, Long leaderId,
                             String status, String description, int sortOrder, long version,
                             LocalDateTime createTime, LocalDateTime updateTime, List<RoleOption> roles, int memberCount) {
    }

    public record DepartmentTree(long id, Long parentId, String deptNo, String name, Long leaderId, String status,
                                 String description, int sortOrder, long version, List<DepartmentTree> children, List<RoleOption> roles, int memberCount) {
    }

    public record MoveDepartment(@Positive Long parentId, @NotNull @PositiveOrZero Long version) {
    }

    public record UserWrite(
            @NotBlank @Size(max = 120) String displayName,
            @NotNull @Positive Long departmentId, @Size(max = 100) String jobTitle,
            @Size(max = 32) String phone, @Email @Size(max = 254) String email,
            Boolean systemAdmin, @PositiveOrZero Long version, List<@NotNull @Positive Long> roleIds) {
    }

    public record UserCreate(
            @NotBlank @Size(max = 120) String displayName,
            @NotNull @Positive Long departmentId, @Size(max = 100) String jobTitle,
            @Size(max = 32) String phone, @Email @Size(max = 254) String email,
            Boolean systemAdmin, @NotBlank @Size(min = 8, max = 72) String initialPassword,
            List<@NotNull @Positive Long> roleIds) {
        @Override
        public String toString() {
            return "UserCreate";
        }
    }

    public record User(long id, String userNo, String displayName, long departmentId, String departmentName,
                       String jobTitle, String phone, String email, String status, boolean systemAdmin,
                       boolean passwordSet, long version, LocalDateTime createTime, LocalDateTime updateTime,
                       List<RoleOption> directRoles, List<RoleOption> inheritedRoles) {
    }

    public record RoleWrite(@NotNull @PositiveOrZero Long version, @NotNull List<@NotNull @Positive Long> roleIds) {
    }

    public record UserAuthorization(long version, List<RoleOption> directRoles, List<RoleOption> inheritedRoles,
                                    List<MatrixRow> effectivePermissions) {
    }

    public record UserOption(long userId, String displayName, String userNo, String departmentName, String status) {
    }

    public record WorkStats(int inProgress, int overdue, int superOverdue, int monthCompleted, int yearCompleted) {
    }

    public record PersonProfile(long id, String userNo, String displayName, String departmentName,
                                String jobTitle, String phone, String email, String status,
                                LocalDate businessDate, LocalDate monthStart, LocalDate yearStart, int superOverdueDays,
                                WorkStats issues, WorkStats presales, WorkStats rdTasks) {
    }

    public record PasswordReset(@NotNull @PositiveOrZero Long version,
                                @NotBlank @Size(min = 8, max = 72) String newPassword) {
        @Override
        public String toString() {
            return "PasswordReset";
        }
    }

    public record Version(@NotNull @PositiveOrZero Long version) {
    }

    public record DictionaryWrite(
            @NotBlank @Size(max = 64) String dictCode, @NotBlank @Size(max = 120) String name,
            @NotBlank @Size(max = 16) String status, @Size(max = 10000) String description,
            @PositiveOrZero Long version) {
    }

    public record Dictionary(long id, String dictCode, String name, String status, String description,
                             long version, LocalDateTime createTime, LocalDateTime updateTime) {
    }

    public record ItemWrite(@NotBlank @Size(max = 64) String itemCode, @NotBlank @Size(max = 120) String label,
                            @NotBlank @Size(max = 16) String status, Integer sortOrder,
                            @PositiveOrZero Long version) {
    }

    public record Item(long id, long dictionaryId, String itemCode, String label, String status, int sortOrder,
                       long version, LocalDateTime createTime, LocalDateTime updateTime) {
    }
}
