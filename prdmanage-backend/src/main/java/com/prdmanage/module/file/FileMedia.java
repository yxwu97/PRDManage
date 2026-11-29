package com.prdmanage.module.file;

import java.nio.charset.StandardCharsets;
import java.util.Locale;

final class FileMedia {

    private FileMedia() {
    }

    static String detect(byte[] header) {
        if (starts(header, 0x89, 'P', 'N', 'G', 13, 10, 26, 10)) return "image/png";
        if (starts(header, 0xff, 0xd8, 0xff)) return "image/jpeg";
        if (starts(header, 'R', 'I', 'F', 'F') && at(header, 8, 'W', 'E', 'B', 'P')) return "image/webp";
        if (starts(header, 'G', 'I', 'F', '8')) return "image/gif";
        if (starts(header, '%', 'P', 'D', 'F', '-')) return "application/pdf";
        if (starts(header, 'P', 'K', 3, 4) || starts(header, 'P', 'K', 5, 6)) return "application/zip";
        if (starts(header, 0x1f, 0x8b)) return "application/gzip";
        if (starts(header, 0xd0, 0xcf, 0x11, 0xe0, 0xa1, 0xb1, 0x1a, 0xe1)) {
            return "application/x-ole-storage";
        }
        return detectText(header);
    }

    static boolean previewable(String type) {
        return "image/png".equals(type) || "image/jpeg".equals(type) || "image/webp".equals(type);
    }

    private static String detectText(byte[] header) {
        String text = new String(header, StandardCharsets.UTF_8).stripLeading()
                .replaceFirst("^\\uFEFF", "").stripLeading().toLowerCase(Locale.ROOT);
        if (text.matches("(?s)^(?:<\\?xml[^>]*>\\s*)?<svg(?:\\s|>|/).*")) return "image/svg+xml";
        if (text.matches("(?s)^<(?:!doctype html|html|head|body|script)(?:\\s|>).*")) return "text/html";
        return text.codePoints().noneMatch(point -> point == 0xfffd
                        || Character.isISOControl(point) && !Character.isWhitespace(point))
                ? "text/plain" : "application/octet-stream";
    }

    private static boolean starts(byte[] actual, int... expected) {
        return at(actual, 0, expected);
    }

    private static boolean at(byte[] actual, int offset, int... expected) {
        if (actual.length < offset + expected.length) {
            return false;
        }
        for (int index = 0; index < expected.length; index++) {
            if (Byte.toUnsignedInt(actual[offset + index]) != expected[index]) {
                return false;
            }
        }
        return true;
    }
}
