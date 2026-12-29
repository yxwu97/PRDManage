package com.prdmanage.module.auth;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.List;
import java.util.Map;

public final class AuthDtos {

    private AuthDtos() {
    }

    public record Login(@NotBlank @Size(max = 64) String userNo, @NotBlank @Size(max = 72) String password) {
        @Override
        public String toString() {
            return "Login";
        }
    }

    public record ChangePassword(@NotBlank @Size(max = 72) String currentPassword,
                                 @NotBlank @Size(min = PasswordPolicy.MIN_LENGTH, max = 72) String newPassword) {
        @Override
        public String toString() {
            return "ChangePassword";
        }
    }

    public record AuthenticatedUser(long id, String userNo, String displayName, boolean systemAdmin,
                                    List<String> roleCodes, List<String> menus, Map<String, List<String>> permissions,
                                    boolean monthlyReviewEnabled, boolean monthlyAdjustmentEntry, String legacyLastMonth) {
    }

    public record Session(String accessToken, Instant expiresAt, AuthenticatedUser user) {
        @Override
        public String toString() {
            return "Session";
        }
    }
}
