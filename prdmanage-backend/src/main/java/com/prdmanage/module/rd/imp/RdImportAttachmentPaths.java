package com.prdmanage.module.rd.imp;

import static com.prdmanage.module.rd.imp.RdImportTypes.*;

import com.prdmanage.module.file.DocumentImportFiles.Content;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.util.Map;
import java.util.Objects;

final class RdImportAttachmentPaths {
    private RdImportAttachmentPaths() {}

    static Content locate(Map<String, Content> originals, String sheet, String work, Attachment item) {
        String link = link(item.link());
        String pathPrefix = normalize(sheet + "/附件/");
        String itemName = normalize(item.name());
        String workName = normalize(work);
        int best = Integer.MAX_VALUE;
        Content selected = null;
        boolean ambiguous = false;
        for (var candidate : originals.entrySet()) {
            int rank = rank(normalize(candidate.getKey()), link, pathPrefix, workName, itemName);
            if (rank < best) {
                best = rank;
                selected = candidate.getValue();
                ambiguous = false;
            } else if (rank == best && selected != null) {
                ambiguous = true;
            }
        }
        if (ambiguous) throw invalid("AMBIGUOUS_ATTACHMENT_NAME", "多个配套附件匹配文件：" + item.name());
        return selected;
    }

    private static int rank(String path, String link, String sheet, String work, String name) {
        String base = RdImportStaging.baseName(path);
        boolean matches = base.equals(name) || numberedName(base, work, name);
        if (link != null && !link.endsWith("/") && matches && pathMatches(path, link)) return 0;
        if (link != null && link.endsWith("/") && matches) {
            String directory = path.substring(0, path.length() - base.length());
            if (pathMatches(directory, link)) return 1;
        }
        if (!matches) return Integer.MAX_VALUE;
        if (path.startsWith(sheet) || path.contains("/" + sheet)) return base.equals(name) ? 2 : 3;
        return base.equals(name) ? 4 : 5;
    }

    private static boolean numberedName(String base, String work, String name) {
        String suffix = "-" + work + "-" + name;
        return base.endsWith(suffix) && base.substring(0, base.length() - suffix.length()).matches("[0-9]+");
    }

    private static boolean pathMatches(String candidate, String link) {
        String reduced = link.replaceFirst("^[^/]+/(?=[^/]+/附件/)", "");
        return candidate.equals(link) || candidate.endsWith("/" + link)
                || candidate.equals(reduced) || candidate.endsWith("/" + reduced);
    }

    private static String link(String raw) {
        if (raw == null || raw.isBlank()) return null;
        try {
            String path = normalize(URLDecoder.decode(raw.replace("+", "%2B"), StandardCharsets.UTF_8));
            if (path.startsWith("/") || path.matches("^[A-Za-z][A-Za-z0-9+.-]*:.*")) return null;
            path = path.replaceFirst("^(?:(?:\\.|\\.\\.)/)+", "");
            return path.contains("/../") ? null : path;
        } catch (IllegalArgumentException malformed) {
            return null;
        }
    }

    private static String normalize(String path) {
        return Normalizer.normalize(Objects.requireNonNull(path).replace('\\', '/'), Normalizer.Form.NFC);
    }
}
