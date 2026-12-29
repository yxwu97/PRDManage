package com.prdmanage.module.file;

import com.prdmanage.module.performance.review.LegacyPeriodPolicy;

import com.prdmanage.common.BusinessClock;
import com.prdmanage.common.CurrentUser;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.time.LocalDateTime;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.multipart.MultipartFile;

@Service
class FileUploadService {
    private final LegacyPeriodPolicy policy;

    private static final Logger LOG = LoggerFactory.getLogger(FileUploadService.class);
    private final FileMapper files;
    private final FileSettings settings;
    private final PrivateFileStorage storage;
    private final AdjustmentAttachmentFormat adjustmentFormats;
    private final BusinessClock clock;
    private final TransactionTemplate transaction;

    FileUploadService(FileMapper files, FileSettings settings, PrivateFileStorage storage, BusinessClock clock,
                      TransactionTemplate transaction, AdjustmentAttachmentFormat adjustmentFormats, LegacyPeriodPolicy policy) {
        this.policy=policy;
        this.files = files;
        this.settings = settings;
        this.storage = storage;
        this.adjustmentFormats = adjustmentFormats;
        this.clock = clock;
        this.transaction = transaction;
    }

    Upload upload(CurrentUser actor, UploadPurpose purpose, MultipartFile part) {
        if (purpose == UploadPurpose.PERF_ADJUSTMENT_ATTACHMENT) policy.requireWritable();
        String name = filename(part.getOriginalFilename());
        String key = UUID.randomUUID().toString().replace("-", "");
        LocalDateTime now = clock.utcDateTime();
        long id = files.create(key, name, purpose, actor.id(), now, now.plus(settings.uploadLease));
        try {
            Content content = receive(part, id, key, purpose, name);
            if (purpose == UploadPurpose.PERF_ADJUSTMENT_ATTACHMENT) {
                storage.checkStage(key, staged -> adjustmentFormats.verify(staged, content.type()));
            }
            LocalDateTime expires = finish(id, content);
            return new Upload(id, name, content.type(), content.size(), expires);
        } catch (IOException failure) {
            fail(id, key);
            throw FileErrors.unavailable();
        } catch (RuntimeException failure) {
            fail(id, key);
            throw failure;
        }
    }

    private Content receive(MultipartFile part, long id, String key, UploadPurpose purpose, String name)
            throws IOException {
        try (InputStream input = part.getInputStream()) {
            byte[] header = input.readNBytes(16_384);
            if (header.length == 0) {
                throw FileErrors.invalidFormat();
            }
            String type = FileMedia.detect(header);
            if (purpose.imageRequired() && !FileMedia.previewable(type)) {
                throw FileErrors.invalidFormat();
            }
            if (purpose == UploadPurpose.PERF_ADJUSTMENT_ATTACHMENT) {
                type = AdjustmentAttachmentFormat.mediaType(name, type);
            }
            try (OutputStream output = openStage(id, key)) {
                output.write(header);
                return new Content(type, DocumentImportFiles.copyLimited(input, output, header.length));
            }
        }
    }

    private OutputStream openStage(long id, String key) {
        return transaction.execute(status -> {
            ongoingUpload(id);
            try {
                return storage.openStage(key);
            } catch (IOException failure) {
                throw FileErrors.unavailable();
            }
        });
    }

    private LocalDateTime finish(long id, Content content) {
        return transaction.execute(status -> {
            StoredFile file = ongoingUpload(id);
            LocalDateTime now = clock.utcDateTime();
            LocalDateTime expires = now.plus(settings.temporaryRetention);
            files.finish(file, content.type(), content.size(), now, expires);
            try {
                storage.publish(file.storageKey());
            } catch (IOException failure) {
                throw FileErrors.unavailable();
            }
            return expires;
        });
    }

    private StoredFile ongoingUpload(long id) {
        StoredFile file = files.lock(id).orElseThrow(FileErrors::unavailable);
        if (file.state() != FileState.UPLOADING || file.expiresAt() == null
                || !clock.utcDateTime().isBefore(file.expiresAt())) {
            throw FileErrors.unavailable();
        }
        return file;
    }

    private void fail(long id, String key) {
        try {
            storage.discardStage(key);
        } catch (IOException ignored) {
            // The scheduled cleanup retries the private object deletion.
        }
        try {
            files.failedUpload(id, clock.utcDateTime());
        } catch (DataAccessException ignored) {
            LOG.warn("Upload cleanup will retry fileId={}", id);
        }
    }

    static String filename(String original) {
        if (original == null) {
            return "file";
        }
        String path = original.replace('\\', '/');
        String base = path.substring(path.lastIndexOf('/') + 1).strip();
        StringBuilder safe = new StringBuilder();
        base.codePoints().filter(point -> !Character.isISOControl(point) && Character.getType(point) != Character.FORMAT)
                .limit(255).forEach(safe::appendCodePoint);
        return safe.isEmpty() || ".".contentEquals(safe) || "..".contentEquals(safe) ? "file" : safe.toString();
    }

    record Upload(long fileId, String originalName, String mediaType, long sizeBytes, LocalDateTime expiresAt) {
    }

    private record Content(String type, long size) {
    }
}
