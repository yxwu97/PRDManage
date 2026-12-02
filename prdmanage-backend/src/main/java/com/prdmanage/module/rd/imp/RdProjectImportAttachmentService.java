package com.prdmanage.module.rd.imp;

import static com.prdmanage.module.rd.imp.RdImportTypes.*;

import com.prdmanage.common.ApiException;
import com.prdmanage.common.BusinessClock;
import com.prdmanage.common.CurrentUser;
import com.prdmanage.module.access.ObjectKey;
import com.prdmanage.module.file.DocumentImportFiles;
import com.prdmanage.module.file.DocumentImportFiles.Content;
import com.prdmanage.module.file.FileBindingService;
import com.prdmanage.module.rd.imp.RdImportDocumentMapper.CurrentDocument;
import java.nio.file.Files;
import java.util.Map;
import org.springframework.stereotype.Service;

@Service
class RdProjectImportAttachmentService {
    private final RdImportDocumentMapper documents;
    private final DocumentImportFiles files;
    private final FileBindingService binding;
    private final BusinessClock clock;

    RdProjectImportAttachmentService(RdImportDocumentMapper documents, DocumentImportFiles files,
                                     FileBindingService binding, BusinessClock clock) {
        this.documents = documents;
        this.files = files;
        this.binding = binding;
        this.clock = clock;
    }

    int apply(CurrentUser actor, ObjectKey target, String sheet, RowSpec row, Map<String, Content> originals) {
        int changed = 0;
        for (var item : row.attachments()) {
            if (applyOne(actor, target, sheet, row.work(), item, originals)) changed++;
        }
        return changed;
    }

    private boolean applyOne(CurrentUser actor, ObjectKey target, String sheet, String work, Attachment attachment,
                             Map<String, Content> originals) {
        String name = attachment.name();
        var supplied = RdImportAttachmentPaths.locate(originals, sheet, work, attachment);
        var current = documents.current(target, name);
        if (supplied == null && current != null && current.fileId() != null && !current.isThumbnail()) return false;
        var candidate = supplied != null ? new Candidate(supplied, false) : fromDocument(actor, name, current);
        if (candidate == null && attachment.embedded() != null) {
            candidate = new Candidate(() -> Files.newInputStream(attachment.embedded().path()), true);
        }
        if (candidate == null) return false;
        if (name.codePointCount(0, name.length()) > 200) throw invalid("ATTACHMENT_NAME_TOO_LONG", "附件名称不能超过 200 字符");
        if (current != null && current.fileId() != null && sameContent(actor, current, candidate)) return false;
        save(actor, target, name, candidate, current);
        return true;
    }

    private Candidate fromDocument(CurrentUser actor, String name, CurrentDocument current) {
        for (var item : documents.matching(name, current == null ? 0 : current.id())) {
            try (var ignored = files.open(actor, item.fileId())) {
                return new Candidate(() -> files.open(actor, item.fileId()), item.isThumbnail());
            } catch (ApiException failure) {
                if (!"RESOURCE_NOT_FOUND".equals(failure.errorCode())) throw failure;
            } catch (java.io.IOException failure) {
                throw invalid("ATTACHMENT_READ_FAILED", "读取已有文档附件失败");
            }
        }
        return null;
    }

    private boolean sameContent(CurrentUser actor, CurrentDocument current, Candidate candidate) {
        String source = DocumentImportFiles.sha256(candidate.content());
        return source.equals(DocumentImportFiles.sha256(() -> files.open(actor, current.fileId())));
    }

    private void save(CurrentUser actor, ObjectKey target, String name, Candidate candidate, CurrentDocument current) {
        var now = clock.utcDateTime();
        long document = current == null ? documents.create(target, name, actor.id(), now) : current.id();
        long file = files.store(actor, name, candidate.content());
        long version = binding.bindDocumentVersion(actor, file,
                () -> documents.insertVersion(document, file, candidate.thumbnail(), actor.id(), now));
        documents.selectVersion(document, version, now);
    }

    private record Candidate(Content content, boolean thumbnail) {}
}
