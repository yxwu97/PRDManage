package com.prdmanage.common;

import java.util.Map;
import org.springframework.http.HttpStatus;

public class ApiException extends RuntimeException {

    private final HttpStatus status;
    private final String errorCode;
    private final Map<String, ?> details;
    private final Long retryAfterSeconds;

    public ApiException(HttpStatus status, String errorCode, String message) {
        this(status, errorCode, message, Map.of(), null);
    }

    public ApiException(HttpStatus status, String errorCode, String message,
                        Map<String, ?> details, Long retryAfterSeconds) {
        super(message);
        this.status = status;
        this.errorCode = errorCode;
        this.details = Map.copyOf(details);
        this.retryAfterSeconds = retryAfterSeconds;
    }

    public HttpStatus status() {
        return status;
    }

    public String errorCode() {
        return errorCode;
    }

    public Map<String, ?> details() {
        return details;
    }

    public Long retryAfterSeconds() {
        return retryAfterSeconds;
    }
}
