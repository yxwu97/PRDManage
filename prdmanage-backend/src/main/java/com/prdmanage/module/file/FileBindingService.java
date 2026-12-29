package com.prdmanage.module.file;

import com.prdmanage.module.performance.review.LegacyPeriodPolicy;

import com.prdmanage.common.BusinessClock;
import com.prdmanage.common.CurrentUser;
import com.prdmanage.module.access.ObjectKey;
import java.io.IOException;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.LongSupplier;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class FileBindingService {
    private final LegacyPeriodPolicy policy;

    private final FileMapper files;
    private final FileBindingMapper bindings;
    private final BusinessClock clock;
    private final FileSettings settings;
    private final PrivateFileStorage storage;
    private final ImagePreview imagePreview;

    FileBindingService(FileMapper files, FileBindingMapper bindings, BusinessClock clock, FileSettings settings,
                       PrivateFileStorage storage, ImagePreview imagePreview, LegacyPeriodPolicy policy) {
        this.policy=policy;
        this.files = files;
        this.bindings = bindings;
        this.clock = clock;
        this.settings = settings;
        this.storage = storage;
        this.imagePreview = imagePreview;
    }

    /**
     * Replace the selected sets while the caller holds the owning business object lock.
     * Omitted purposes are left intact. Each supplied list is the complete set for its purpose.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void replace(CurrentUser actor, ObjectKey owner, Map<UploadPurpose, List<Long>> requested) {
        if (owner.targetType() == com.prdmanage.module.access.TargetType.PERFORMANCE_ADJUSTMENT) policy.lockWritable();
        var changes = new TreeMap<Long, Change>();
        requested.forEach((purpose, ids) -> collectChanges(owner, purpose, ids, changes));
        LocalDateTime now = clock.utcDateTime();
        changes.forEach((id, change) -> apply(actor, owner, id, change, now));
    }

    /** The caller inserts the comment in the same transaction. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void bindCommentAttachments(CurrentUser actor, long commentId, List<Long> fileIds) {
        var sorted = new TreeSet<Long>();
        for (Long fileId : fileIds) {
            if (fileId == null || fileId <= 0 || !sorted.add(fileId)) throw FileErrors.invalidBinding();
        }
        var now = clock.utcDateTime();
        for (long fileId : sorted) {
            var file = lockClaimable(actor, UploadPurpose.COMMENT_ATTACHMENT, fileId, now);
            bindings.insert(commentId, file.id(), file.purpose(), now);
            files.transition(file.id(), FileState.BOUND, null, now);
        }
    }

    /** The caller locks the owning object and document, then supplies the version-row insert. */
    @Transactional(propagation = Propagation.MANDATORY)
    public long bindDocumentVersion(CurrentUser actor, long fileId, LongSupplier insertVersion) {
        var now = clock.utcDateTime();
        var file = lockClaimable(actor, UploadPurpose.DOCUMENT_VERSION, fileId, now);
        long versionId = insertVersion.getAsLong();
        files.transition(file.id(), FileState.BOUND, null, now);
        return versionId;
    }

    /** Releases files after their caller has removed the owning rows in the same transaction. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void unbindRemovedFiles(Collection<Long> fileIds) {
        var now = clock.utcDateTime();
        for (long id : new TreeSet<>(fileIds)) {
            var file = files.lock(id).orElseThrow(FileErrors::invalidBinding);
            if (file.state() == FileState.BOUND && !bindings.hasBinding(id)) {
                files.transition(id, FileState.UNBOUND, now.plus(settings.unboundRetention), now);
            }
        }
    }

    /** Call while holding the device-model write lock. */
    @Transactional(propagation = Propagation.MANDATORY)
    public long bindDeviceImage(CurrentUser actor, long modelId, long fileId, int sortOrder) {
        var now = clock.utcDateTime();
        var file = lockClaimable(actor, UploadPurpose.DEVICE_IMAGE, fileId, now);
        try {
            var dimensions = imagePreview.dimensions(storage.read(file.storageKey()));
            long image = bindings.insertDeviceImage(modelId, file.id(), sortOrder, dimensions, now);
            files.transition(file.id(), FileState.BOUND, null, now);
            return image;
        } catch (IOException failure) {
            throw FileErrors.unavailable();
        }
    }

    /** The caller clears or replaces the thumbnail before removing its binding. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void unbindDeviceImage(long modelId, long fileId) {
        StoredFile file = files.lock(fileId).orElseThrow(FileErrors::invalidBinding);
        if (file.purpose() != UploadPurpose.DEVICE_IMAGE || file.state() != FileState.BOUND
                || bindings.owner(fileId, file.purpose()).map(ObjectKey::targetId).orElse(0L) != modelId) {
            throw FileErrors.invalidBinding();
        }
        unbind(modelId, file, clock.utcDateTime());
    }

    private void collectChanges(ObjectKey owner, UploadPurpose purpose, List<Long> ids, Map<Long, Change> changes) {
        if (purpose.targetType() != owner.targetType() || purpose == UploadPurpose.DEVICE_IMAGE || ids == null) {
            throw FileErrors.invalidBinding();
        }
        Set<Long> desired = new HashSet<>();
        for (Long id : ids) {
            if (id == null || id <= 0 || !desired.add(id)) {
                throw FileErrors.invalidBinding();
            }
        }
        for (long old : bindings.list(owner.targetId(), purpose)) {
            put(changes, old, purpose, desired.remove(old) ? Action.KEEP : Action.REMOVE);
        }
        desired.forEach(id -> put(changes, id, purpose, Action.ADD));
    }

    private static void put(Map<Long, Change> changes, long id, UploadPurpose purpose, Action action) {
        if (changes.putIfAbsent(id, new Change(purpose, action)) != null) {
            throw FileErrors.invalidBinding();
        }
    }

    private void apply(CurrentUser actor, ObjectKey owner, long id, Change change, LocalDateTime now) {
        StoredFile file = files.lock(id).orElseThrow(FileErrors::invalidBinding);
        if (file.purpose() != change.purpose()) {
            throw FileErrors.invalidBinding();
        }
        if (change.action() == Action.ADD) {
            bind(actor, owner, file, now);
            return;
        }
        if (file.state() != FileState.BOUND) {
            throw FileErrors.invalidBinding();
        }
        if (change.action() == Action.REMOVE) {
            unbind(owner.targetId(), file, now);
        }
    }

    private void bind(CurrentUser actor, ObjectKey owner, StoredFile file, LocalDateTime now) {
        requireClaimable(actor, file, now);
        bindings.insert(owner.targetId(), file.id(), file.purpose(), now);
        files.transition(file.id(), FileState.BOUND, null, now);
    }

    private void requireClaimable(CurrentUser actor, StoredFile file, LocalDateTime now) {
        if (actor == null || file.uploadedBy() != actor.id() || file.state() != FileState.TEMP
                || file.expiresAt() == null || !now.isBefore(file.expiresAt()) || bindings.hasBinding(file.id())) {
            throw FileErrors.invalidBinding();
        }
    }

    private StoredFile lockClaimable(CurrentUser actor, UploadPurpose purpose, long id, LocalDateTime now) {
        var file = files.lock(id).orElseThrow(FileErrors::invalidBinding);
        if (file.purpose() != purpose) throw FileErrors.invalidBinding();
        requireClaimable(actor, file, now);
        return file;
    }

    private void unbind(long ownerId, StoredFile file, LocalDateTime now) {
        bindings.delete(ownerId, file.id(), file.purpose());
        files.transition(file.id(), FileState.UNBOUND, now.plus(settings.unboundRetention), now);
    }

    private enum Action {
        KEEP, ADD, REMOVE
    }

    private record Change(UploadPurpose purpose, Action action) {
    }
}
