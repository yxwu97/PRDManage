package com.prdmanage.module.rd.imp;

import static com.prdmanage.module.rd.imp.RdImportTypes.invalid;

import com.prdmanage.common.ApiException;
import com.prdmanage.module.file.DocumentImportFiles;
import com.prdmanage.module.file.DocumentImportFiles.Content;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.zip.ZipFile;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.web.multipart.MultipartFile;

final class RdImportStaging implements AutoCloseable {
    private static final Logger LOG = LoggerFactory.getLogger(RdImportStaging.class);

    final Path directory;
    final Path workbook;
    final String fileName;
    final Map<String, Content> originals;
    private ZipFile archive;

    private RdImportStaging(Path directory, String name) {
        this.directory = directory;
        this.workbook = directory.resolve("workbook.xlsx");
        this.fileName = name;
        this.originals = new LinkedHashMap<>();
    }

    static RdImportStaging prepare(MultipartFile workbook, List<MultipartFile> attachments) {
        String name = baseName(workbook.getOriginalFilename());
        if (!name.toLowerCase(Locale.ROOT).endsWith(".xlsx") || workbook.isEmpty()) {
            throw invalid("INVALID_IMPORT_WORKBOOK", "请上传非空的 .xlsx 工作簿");
        }
        if (name.codePointCount(0, name.length()) > 255) throw invalid("INVALID_IMPORT_WORKBOOK", "工作簿名过长");
        var stage = create(name);
        try {
            stage.copy(workbook, stage.workbook);
            stage.prepareOriginals(attachments == null ? List.of() : attachments);
            return stage;
        } catch (IOException failure) {
            stage.close();
            throw invalid("INVALID_IMPORT_ATTACHMENTS", "无法读取上传文件或附件 ZIP");
        } catch (RuntimeException failure) {
            stage.close();
            throw failure;
        }
    }

    private static RdImportStaging create(String name) {
        try {
            return new RdImportStaging(Files.createTempDirectory("prd-rd-import-"), name);
        } catch (IOException failure) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "RETRYABLE_STORAGE_ERROR", "导入暂存目录不可用");
        }
    }

    private void prepareOriginals(List<MultipartFile> parts) throws IOException {
        long zipCount = parts.stream().filter(RdImportStaging::isZip).count();
        if (zipCount != 0 && parts.size() != 1) {
            throw invalid("INVALID_IMPORT_ATTACHMENTS", "请上传一个 ZIP 或多份原件，不能混合上传");
        }
        if (zipCount == 1) {
            Path path = directory.resolve("attachments.zip");
            copy(parts.getFirst(), path);
            archive = new ZipFile(path.toFile());
            indexArchive();
            return;
        }
        for (var part : parts) {
            String name = baseName(part.getOriginalFilename());
            if (name.isEmpty() || part.isEmpty()) throw invalid("INVALID_IMPORT_ATTACHMENTS", "附件名称和内容不能为空");
            Path path = Files.createTempFile(directory, "original-", ".part");
            copy(part, path);
            add(name, () -> Files.newInputStream(path));
        }
    }

    private static boolean isZip(MultipartFile part) {
        return baseName(part.getOriginalFilename()).toLowerCase(Locale.ROOT).endsWith(".zip");
    }

    private void indexArchive() throws IOException {
        var entries = archive.entries();
        while (entries.hasMoreElements()) {
            var entry = entries.nextElement();
            String name = archivePath(entry.getName());
            if (entry.isDirectory()) continue;
            DocumentImportFiles.requireSize(entry.getSize());
            try (var input = archive.getInputStream(entry)) {
                DocumentImportFiles.copyLimited(input, OutputStream.nullOutputStream());
            }
            add(name, () -> archive.getInputStream(entry));
        }
    }

    private void add(String name, Content content) {
        if (originals.putIfAbsent(name, content) != null) {
            throw invalid("INVALID_IMPORT_ATTACHMENTS", "附件中存在重复文件路径或文件名");
        }
    }

    private void copy(MultipartFile part, Path target) throws IOException {
        DocumentImportFiles.requireSize(part.getSize());
        try (var input = part.getInputStream(); var output = Files.newOutputStream(target)) {
            DocumentImportFiles.copyLimited(input, output);
        }
    }

    private static String archivePath(String name) {
        String path = name.replace('\\', '/');
        var safe = new ArrayList<String>();
        if (path.startsWith("/") || path.matches("^[A-Za-z]:.*") || path.contains("\u0000")) {
            throw invalid("INVALID_IMPORT_ATTACHMENTS", "ZIP 附件路径不安全");
        }
        for (String part : path.split("/")) {
            if (part.equals("..")) throw invalid("INVALID_IMPORT_ATTACHMENTS", "ZIP 附件路径不安全");
            if (!part.isEmpty() && !part.equals(".")) safe.add(part);
        }
        if (safe.isEmpty()) throw invalid("INVALID_IMPORT_ATTACHMENTS", "ZIP 附件路径为空");
        return String.join("/", safe);
    }

    static String baseName(String path) {
        if (path == null) return "";
        String name = path.replace('\\', '/');
        return name.substring(name.lastIndexOf('/') + 1).strip();
    }

    @Override
    public void close() {
        if (archive != null) {
            try { archive.close(); }
            catch (IOException failure) { LOG.warn("Unable to close document import archive"); }
        }
        try (var files = Files.walk(directory)) {
            for (var path : files.sorted(Comparator.reverseOrder()).toList()) Files.deleteIfExists(path);
        } catch (IOException failure) {
            LOG.warn("Unable to remove research import staging directory");
        }
    }
}
