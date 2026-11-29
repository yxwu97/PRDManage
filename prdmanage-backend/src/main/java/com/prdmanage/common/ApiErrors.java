package com.prdmanage.common;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;

@Component
public class ApiErrors {

    private static final Logger LOG = LoggerFactory.getLogger(ApiErrors.class);
    private final ObjectMapper mapper;

    public ApiErrors(ObjectMapper mapper) {
        this.mapper = mapper;
    }

    public ResponseEntity<Result<Map<String, Object>>> response(HttpServletRequest request, ApiException error) {
        var response = ResponseEntity.status(error.status()).contentType(MediaType.APPLICATION_JSON);
        if (error.retryAfterSeconds() != null) {
            response.header(HttpHeaders.RETRY_AFTER, error.retryAfterSeconds().toString());
        }
        return response.body(body(request, error));
    }

    public void write(HttpServletRequest request, HttpServletResponse response, ApiException error) throws IOException {
        response.setStatus(error.status().value());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        if (error.retryAfterSeconds() != null) {
            response.setHeader(HttpHeaders.RETRY_AFTER, error.retryAfterSeconds().toString());
        }
        mapper.writeValue(response.getOutputStream(), body(request, error));
    }

    private Result<Map<String, Object>> body(HttpServletRequest request, ApiException error) {
        String requestId = RequestIds.get(request);
        LOG.warn("requestId={} http={} errorCode={}", requestId, error.status().value(), error.errorCode());
        var data = new LinkedHashMap<String, Object>(error.details());
        data.put("errorCode", error.errorCode());
        data.put("requestId", requestId);
        return new Result<>(error.status().value(), error.getMessage(), data);
    }
}
