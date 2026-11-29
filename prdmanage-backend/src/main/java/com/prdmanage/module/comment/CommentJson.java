package com.prdmanage.module.comment;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.prdmanage.module.access.ObjectKey;
import com.prdmanage.module.comment.CommentTypes.RenderedSegment;
import com.prdmanage.module.comment.CommentTypes.Segment;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.List;
import org.springframework.stereotype.Component;

@Component
class CommentJson {
    private final ObjectMapper mapper;

    CommentJson(ObjectMapper mapper) {
        this.mapper = mapper;
    }

    byte[] requestId(String id) {
        if (!StandardCharsets.UTF_8.newEncoder().canEncode(id)) {
            throw CommentErrors.invalid("clientRequestId", "请求编号包含无效字符");
        }
        byte[] bytes = id.getBytes(StandardCharsets.UTF_8);
        if (bytes.length > 64) {
            throw CommentErrors.invalid("clientRequestId", "请求编号不能超过 64 字节");
        }
        return bytes;
    }

    byte[] digest(ObjectKey target, Long parentId, List<Segment> body, List<Long> attachments) {
        try {
            // Existing replays can predate attachments and must retain their original digest.
            Object payload = attachments.isEmpty() ? new RequestPayload(target, parentId, body)
                    : new AttachmentRequestPayload(target, parentId, body, attachments);
            return MessageDigest.getInstance("SHA-256").digest(mapper.writeValueAsBytes(payload));
        } catch (NoSuchAlgorithmException | JsonProcessingException failure) {
            throw new IllegalStateException("无法计算评论请求摘要", failure);
        }
    }

    String write(List<RenderedSegment> body) {
        try {
            return mapper.writeValueAsString(body);
        } catch (JsonProcessingException failure) {
            throw new IllegalStateException("无法保存评论正文", failure);
        }
    }

    List<RenderedSegment> read(String body) {
        try {
            return mapper.readValue(body, new TypeReference<List<RenderedSegment>>() { });
        } catch (JsonProcessingException failure) {
            throw new IllegalStateException("评论正文格式错误", failure);
        }
    }

    private record RequestPayload(ObjectKey target, Long parentId, List<Segment> body) {
    }

    private record AttachmentRequestPayload(ObjectKey target, Long parentId, List<Segment> body,
                                            List<Long> attachmentFileIds) {
    }
}
