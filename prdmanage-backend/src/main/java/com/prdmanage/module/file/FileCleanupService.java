package com.prdmanage.module.file;

import com.prdmanage.common.BusinessClock;
import java.io.IOException;
import java.time.LocalDateTime;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

@Service
class FileCleanupService {

    private static final Logger LOG = LoggerFactory.getLogger(FileCleanupService.class);
    private final FileMapper files;
    private final FileBindingMapper bindings;
    private final PrivateFileStorage storage;
    private final FileSettings settings;
    private final BusinessClock clock;
    private final TransactionTemplate transaction;

    FileCleanupService(FileMapper files, FileBindingMapper bindings, PrivateFileStorage storage,
                       FileSettings settings, BusinessClock clock, TransactionTemplate transaction) {
        this.files = files;
        this.bindings = bindings;
        this.storage = storage;
        this.settings = settings;
        this.clock = clock;
        this.transaction = transaction;
    }

    CleanupResult clean() {
        int cleaned = 0;
        int failed = 0;
        for (long id : files.expired(clock.utcDateTime(), settings.cleanupBatchSize)) {
            PurgeOutcome outcome = purge(id);
            if (outcome == PurgeOutcome.CLEANED) cleaned++;
            if (outcome == PurgeOutcome.FAILED) failed++;
        }
        return new CleanupResult(cleaned, failed);
    }

    private PurgeOutcome purge(long id) {
        Claim claim = transaction.execute(status -> claim(id));
        if (claim == null) {
            return PurgeOutcome.SKIPPED;
        }
        try {
            storage.remove(claim.key());
        } catch (IOException failure) {
            LOG.warn("File cleanup will retry fileId={}", id);
            return PurgeOutcome.FAILED;
        }
        return files.purged(id, claim.expiresAt(), clock.utcDateTime())
                ? PurgeOutcome.CLEANED : PurgeOutcome.SKIPPED;
    }

    private Claim claim(long id) {
        StoredFile file = files.lock(id).orElse(null);
        LocalDateTime now = clock.utcDateTime();
        if (file == null || file.state() == FileState.BOUND || file.state() == FileState.PURGED
                || file.expiresAt() == null || now.isBefore(file.expiresAt()) || bindings.hasBinding(id)) {
            return null;
        }
        LocalDateTime expires = now.plus(settings.purgeLease);
        files.transition(id, FileState.PURGING, expires, now);
        return new Claim(file.storageKey(), expires);
    }

    record CleanupResult(int cleanedCount, int failedCount) {
    }

    private record Claim(String key, LocalDateTime expiresAt) {
    }

    private enum PurgeOutcome {
        CLEANED, FAILED, SKIPPED
    }
}
