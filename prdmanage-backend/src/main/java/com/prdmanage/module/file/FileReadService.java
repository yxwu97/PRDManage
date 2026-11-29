package com.prdmanage.module.file;

import com.prdmanage.common.BusinessClock;
import com.prdmanage.common.CurrentUser;
import com.prdmanage.module.access.ObjectAccessService;
import java.io.IOException;
import java.io.InputStream;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class FileReadService {

    private final FileMapper files;
    private final FileBindingMapper bindings;
    private final ObjectAccessService access;
    private final PrivateFileStorage storage;
    private final BusinessClock clock;

    FileReadService(FileMapper files, FileBindingMapper bindings, ObjectAccessService access,
                    PrivateFileStorage storage, BusinessClock clock) {
        this.files = files;
        this.bindings = bindings;
        this.access = access;
        this.storage = storage;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public ReadableFile open(CurrentUser actor, long id, boolean preview) {
        StoredFile file = files.get(id).orElseThrow(FileErrors::notFound);
        authorize(actor, file, preview);
        if (preview && !FileMedia.previewable(file.mediaType())) {
            throw FileErrors.unsupportedPreview();
        }
        try {
            return new ReadableFile(file.originalName(), file.sizeBytes(), storage.read(file.storageKey()));
        } catch (IOException failure) {
            throw FileErrors.unavailable();
        }
    }

    private void authorize(CurrentUser actor, StoredFile file, boolean preview) {
        if (file.state() == FileState.BOUND) {
            var owner = bindings.owner(file.id(), file.purpose()).orElseThrow(FileErrors::notFound);
            access.requireReadable(actor, owner);
            return;
        }
        if (actor == null || !preview || file.state() != FileState.TEMP || file.uploadedBy() != actor.id()
                || file.expiresAt() == null || !clock.utcDateTime().isBefore(file.expiresAt())) {
            throw FileErrors.notFound();
        }
    }

    record ReadableFile(String originalName, long sizeBytes, InputStream content) {
    }
}
