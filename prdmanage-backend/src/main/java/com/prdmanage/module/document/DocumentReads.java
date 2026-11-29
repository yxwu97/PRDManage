package com.prdmanage.module.document;

import com.prdmanage.common.CurrentUser;
import com.prdmanage.common.PageResult;
import com.prdmanage.module.access.CollaborationPage;
import com.prdmanage.module.access.ObjectAccessService;
import com.prdmanage.module.document.DocumentQueries.Filter;
import com.prdmanage.module.document.DocumentTypes.Item;
import com.prdmanage.module.document.DocumentTypes.VersionItem;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class DocumentReads {

    private final DocumentQueries queries;
    private final DocumentMapper documents;
    private final ObjectAccessService access;

    DocumentReads(DocumentQueries queries, DocumentMapper documents, ObjectAccessService access) {
        this.queries = queries;
        this.documents = documents;
        this.access = access;
    }

    @Transactional(readOnly = true)
    public PageResult<Item> list(CurrentUser actor, Filter filter, CollaborationPage page) {
        return queries.list(actor, filter, page);
    }

    @Transactional(readOnly = true)
    public PageResult<VersionItem> versions(CurrentUser actor, long id, CollaborationPage page) {
        requireReadable(actor, id);
        return queries.versions(id, page);
    }

    @Transactional(readOnly = true)
    public long versionFile(CurrentUser actor, long id, long versionId) {
        requireReadable(actor, id);
        return documents.version(id, versionId).orElseThrow(DocumentErrors::missing).fileId();
    }

    private void requireReadable(CurrentUser actor, long id) {
        var document = documents.find(id, false).orElseThrow(DocumentErrors::missing);
        access.requireReadable(actor, document.target());
    }
}
