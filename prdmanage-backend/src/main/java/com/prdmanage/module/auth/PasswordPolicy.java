package com.prdmanage.module.auth;

import com.prdmanage.common.ApiException;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Component;

@Component
public class PasswordPolicy {

    private final BCryptPasswordEncoder encoder = new BCryptPasswordEncoder();
    private final String dummyHash = encoder.encode("invalid-account-password-check");

    boolean matches(String candidate, String hash) {
        if (candidate.getBytes(StandardCharsets.UTF_8).length > 72) {
            return false;
        }
        return encoder.matches(candidate, hash == null ? dummyHash : hash) && hash != null;
    }

    public String hash(String value, String field) {
        if (value == null || value.isBlank() || value.length() < 8
                || value.getBytes(StandardCharsets.UTF_8).length > 72) {
            String message = "密码至少需要 8 个字符，且不能超过 72 个 UTF-8 字节";
            throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "VALIDATION_FAILED",
                    message, Map.of("fieldErrors", Map.of(field, message)), null);
        }
        return encoder.encode(value);
    }
}
