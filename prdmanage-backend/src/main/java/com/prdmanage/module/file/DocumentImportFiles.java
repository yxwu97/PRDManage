package com.prdmanage.module.file;

import com.prdmanage.common.BusinessClock;
import com.prdmanage.common.CurrentUser;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.security.DigestOutputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

@Service
public class DocumentImportFiles {
    private static final Logger LOG = LoggerFactory.getLogger(DocumentImportFiles.class);

    private final FileMapper files;
    private final PrivateFileStorage storage;
    private final FileReadService reads;
    private final FileSettings settings;
    private final BusinessClock clock;

    DocumentImportFiles(FileMapper files, PrivateFileStorage storage, FileReadService reads,
                        FileSettings settings, BusinessClock clock) {
        this.files = files;
        this.storage = storage;
        this.reads = reads;
        this.settings = settings;
        this.clock = clock;
    }

    @FunctionalInterface
    public interface Content {
        InputStream open() throws IOException;
    }

    public static void requireSize(long bytes) {
        if (bytes > FileSettings.MAX_BYTES) throw FileErrors.tooLarge();
    }

    public static long copyLimited(InputStream input, OutputStream output) throws IOException {
        return copyLimited(input, output, 0);
    }

    static long copyLimited(InputStream input, OutputStream output, long size) throws IOException {
        requireSize(size);
        byte[] buffer = new byte[8192];
        int bytes;
        while ((bytes = input.read(buffer)) != -1) {
            size += bytes;
            requireSize(size);
            output.write(buffer, 0, bytes);
        }
        return size;
    }

    public static String sha256(Content source) {
        try (InputStream input = source.open()) {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            copyLimited(input, new DigestOutputStream(OutputStream.nullOutputStream(), digest));
            return HexFormat.of().formatHex(digest.digest());
        } catch (IOException failure) {
            throw FileErrors.unavailable();
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    public InputStream open(CurrentUser actor, long fileId) {
        var file = reads.open(actor, fileId, false);
        try {
            requireSize(file.sizeBytes());
        } catch (RuntimeException failure) {
            try (var ignored = file.content()) {
                throw failure;
            } catch (IOException cleanup) {
                failure.addSuppressed(cleanup);
                throw failure;
            }
        }
        return file.content();
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public long store(CurrentUser actor, String name, Content source) {
        String key = UUID.randomUUID().toString().replace("-", "");
        var now = clock.utcDateTime();
        long id = files.create(key, FileUploadService.filename(name), UploadPurpose.DOCUMENT_VERSION,
                actor.id(), now, now.plus(settings.uploadLease));
        removeOnRollback(key);
        try (InputStream input = source.open()) {
            byte[] header = input.readNBytes(16_384);
            if (header.length == 0) throw FileErrors.invalidFormat();
            long size;
            try (OutputStream output = storage.openStage(key)) {
                output.write(header);
                size = copyLimited(input, output, header.length);
            }
            var finishedAt = clock.utcDateTime();
            files.finish(files.lock(id).orElseThrow(FileErrors::unavailable), FileMedia.detect(header), size,
                    finishedAt, finishedAt.plus(settings.temporaryRetention));
            storage.publish(key);
            return id;
        } catch (IOException failure) {
            throw FileErrors.unavailable();
        }
    }

    private void removeOnRollback(String key) {
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCompletion(int status) {
                if (status != STATUS_ROLLED_BACK) return;
                try {
                    storage.remove(key);
                } catch (IOException failure) {
                    LOG.warn("Unable to remove rolled-back document import file");
                }
            }
        });
    }
}
