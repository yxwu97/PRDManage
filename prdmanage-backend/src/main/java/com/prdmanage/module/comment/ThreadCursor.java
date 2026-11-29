package com.prdmanage.module.comment;

import com.prdmanage.module.access.ObjectKey;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.DateTimeException;
import java.time.LocalDateTime;
import java.util.Base64;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
class ThreadCursor {
    private final SecretKeySpec key;

    ThreadCursor(@Value("${prdmanage.auth.jwt-secret:}") String configuredKey) {
        byte[] secret;
        if (configuredKey.isBlank()) {
            secret = new byte[32];
            new SecureRandom().nextBytes(secret);
        } else {
            secret = Base64.getDecoder().decode(configuredKey);
        }
        this.key = new SecretKeySpec(sign(secret, "prdmanage:comment-cursor:v1"), "HmacSHA256");
    }

    String encode(ObjectKey object, Long parent, LocalDateTime created, long id) {
        String payload = context(object, parent) + ":" + id + ":" + created;
        var encoder = Base64.getUrlEncoder().withoutPadding();
        return encoder.encodeToString(payload.getBytes(StandardCharsets.UTF_8)) + "." +
                encoder.encodeToString(sign(key.getEncoded(), payload));
    }

    Position decode(String cursor, ObjectKey object, Long parent) {
        if (cursor == null) {
            return null;
        }
        try {
            if (cursor.length() > 256) {
                throw new IllegalArgumentException();
            }
            String[] tokens = cursor.split("\\.", -1);
            if (tokens.length != 2) {
                throw new IllegalArgumentException();
            }
            var decoder = Base64.getUrlDecoder();
            String payload = new String(decoder.decode(tokens[0]), StandardCharsets.UTF_8);
            String prefix = context(object, parent) + ":";
            if (!payload.startsWith(prefix) || !MessageDigest.isEqual(decoder.decode(tokens[1]),
                    sign(key.getEncoded(), payload))) {
                throw new IllegalArgumentException();
            }
            String[] boundary = payload.substring(prefix.length()).split(":", 2);
            if (boundary.length != 2) {
                throw new IllegalArgumentException();
            }
            return new Position(LocalDateTime.parse(boundary[1]), Long.parseLong(boundary[0]));
        } catch (IllegalArgumentException | DateTimeException failure) {
            throw CommentErrors.invalid("cursor", "分页游标无效，请重新加载评论");
        }
    }

    private static String context(ObjectKey target, Long parent) {
        return target.targetType() + ":" + target.targetId() + ":" +
                (parent == null ? "0:DESC" : parent + ":ASC");
    }

    private static byte[] sign(byte[] secret, String message) {
        try {
            var mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret, "HmacSHA256"));
            return mac.doFinal(message.getBytes(StandardCharsets.UTF_8));
        } catch (GeneralSecurityException failure) {
            throw new IllegalStateException("无法签名评论游标", failure);
        }
    }

    record Position(LocalDateTime created, long id) {
    }
}
