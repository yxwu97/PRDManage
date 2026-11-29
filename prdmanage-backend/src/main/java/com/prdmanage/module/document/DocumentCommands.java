package com.prdmanage.module.document;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.prdmanage.module.document.DocumentTypes.Append;
import com.prdmanage.module.document.DocumentTypes.Create;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import org.springframework.stereotype.Component;

@Component
class DocumentCommands {

    private final ObjectMapper json;

    DocumentCommands(ObjectMapper json) {
        this.json = json;
    }

    Create validate(Create input) {
        validateFields(input.clientRequestId(), input.description());
        return new Create(input.targetType(), input.targetId(), input.name().strip(), input.categoryItemId(),
                input.versionNo().strip(), input.fileId(), input.clientRequestId(), description(input.description()));
    }

    Append validate(Append input) {
        validateFields(input.clientRequestId(), input.description());
        return new Append(input.version(), input.versionNo().strip(), input.fileId(), input.clientRequestId(),
                description(input.description()));
    }

    private static String description(String text) {
        return text == null || text.isBlank() ? null : text.strip();
    }

    private static void validateFields(String requestId, String description) {
        if (!StandardCharsets.UTF_8.newEncoder().canEncode(requestId)
                || requestId.codePoints().anyMatch(Character::isISOControl)
                || requestId.getBytes(StandardCharsets.UTF_8).length > 64) {
            throw DocumentErrors.invalid("clientRequestId", "请求编号须有效且不能超过 64 字节");
        }
        if (description != null && (!StandardCharsets.UTF_8.newEncoder().canEncode(description)
                || description.getBytes(StandardCharsets.UTF_8).length > 65535)) {
            throw DocumentErrors.invalid("description", "版本说明须有效且不能超过 65535 字节");
        }
    }

    byte[] digest(String operation, Long documentId, Object data) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(
                    json.writeValueAsBytes(new CanonicalRequest(operation, documentId, data)));
        } catch (JsonProcessingException | NoSuchAlgorithmException failure) {
            throw new IllegalStateException("无法计算文档请求摘要", failure);
        }
    }

    private record CanonicalRequest(String operation, Long documentId, Object data) {
    }
}
