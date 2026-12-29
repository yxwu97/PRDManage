package com.prdmanage.module.document;

import com.prdmanage.common.BusinessClock;
import com.prdmanage.common.CurrentUser;
import com.prdmanage.module.access.ObjectAccessService;
import com.prdmanage.module.access.ObjectKey;
import com.prdmanage.module.document.DocumentTypes.Append;
import com.prdmanage.module.document.DocumentTypes.Create;
import com.prdmanage.module.document.DocumentTypes.WriteResult;
import com.prdmanage.module.file.FileBindingService;
import com.prdmanage.module.system.OperationAudit;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Optional;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
class DocumentWrites {

    private final DocumentMapper documents;
    private final DocumentRequests requests;
    private final DocumentCommands commands;
    private final ObjectAccessService access;
    private final FileBindingService files;
    private final OperationAudit audit;
    private final BusinessClock clock;

    DocumentWrites(DocumentMapper documents, DocumentRequests requests, DocumentCommands commands,
                   ObjectAccessService access, FileBindingService files, OperationAudit audit, BusinessClock clock) {
        this.documents = documents;
        this.requests = requests;
        this.commands = commands;
        this.access = access;
        this.files = files;
        this.audit = audit;
        this.clock = clock;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED, propagation = Propagation.REQUIRES_NEW)
    public WriteResult create(CurrentUser actor, Create input) {
        if (!input.targetType().supportsDocuments()) {
            throw DocumentErrors.invalid("targetType", "请选择支持绑定文档的业务对象");
        }
        var target = new ObjectKey(input.targetType(), input.targetId());
        access.requireReadable(actor, target);
        var request = new Request(input.clientRequestId(), commands.digest("CREATE", null, input));
        var replay = claim(actor, request);
        if (replay.isPresent()) return replay.get();

        access.lockWritable(actor, target);
        documents.requireWritableLink(target);
        if (!documents.categoryAvailable(input.categoryItemId())) {
            throw DocumentErrors.invalid("categoryItemId", "请选择启用的文档分类");
        }
        long id = documents.insert(target, input.name(), input.categoryItemId(), actor.id(), clock.utcDateTime());
        return save(actor, request, id, 0, new VersionWrite(input.fileId(), input.versionNo(), input.description()),
                "CREATE");
    }

    @Transactional(isolation = Isolation.READ_COMMITTED, propagation = Propagation.REQUIRES_NEW)
    public WriteResult append(CurrentUser actor, long id, Append input) {
        var original = documents.find(id, false).orElseThrow(DocumentErrors::missing);
        access.requireReadable(actor, original.target());
        var request = new Request(input.clientRequestId(), commands.digest("APPEND", id, input));
        var replay = claim(actor, request);
        if (replay.isPresent()) return replay.get();

        access.lockWritable(actor, original.target());
        documents.requireWritableLink(original.target());
        var current = documents.find(id, true).orElseThrow(DocumentErrors::missing);
        if (current.version() != input.version()) throw DocumentErrors.versionConflict();
        if (documents.hasVersionNo(id, input.versionNo())) throw DocumentErrors.duplicateVersion();
        return save(actor, request, id, current.version() + 1,
                new VersionWrite(input.fileId(), input.versionNo(), input.description()), "APPEND_VERSION");
    }

    private Optional<WriteResult> claim(CurrentUser actor, Request request) {
        var saved = requests.claim(actor.id(), request.bytes(), request.digest(), clock.utcDateTime());
        if (!MessageDigest.isEqual(saved.requestDigest(), request.digest())) {
            throw DocumentErrors.conflict();
        }
        if (saved.documentId() == null) return Optional.empty();
        long version = documents.versionAtCommit(saved.documentId(), saved.versionId());
        return Optional.of(result(saved.documentId(), version, saved.versionId()));
    }

    private WriteResult save(CurrentUser actor, Request request, long id, long version, VersionWrite input, String action) {
        long versionId = files.bindDocumentVersion(actor, input.fileId(),
                () -> documents.insertVersion(id, input.fileId(), input.number(), input.description(),
                        actor.id(), clock.utcDateTime()));
        var now = clock.utcDateTime();
        documents.selectCurrent(id, versionId, version, now);
        audit.record(actor.id(), "DOCUMENT", id, action);
        requests.complete(actor.id(), request.bytes(), id, versionId, clock.utcDateTime());
        return result(id, version, versionId);
    }

    private WriteResult result(long id, long version, long versionId) {
        return new WriteResult(id, version, documents.version(id, versionId).orElseThrow(DocumentErrors::missing));
    }

    private record Request(String id, byte[] digest) {
        byte[] bytes() {
            return id.getBytes(StandardCharsets.UTF_8);
        }
    }

    private record VersionWrite(long fileId, String number, String description) {
    }
}
