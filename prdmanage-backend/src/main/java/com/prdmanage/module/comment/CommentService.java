package com.prdmanage.module.comment;

import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.prdmanage.common.BusinessClock;
import com.prdmanage.common.CurrentUser;
import com.prdmanage.module.access.ObjectAccessService;
import com.prdmanage.module.access.ObjectKey;
import com.prdmanage.module.comment.CommentMapper.NewComment;
import com.prdmanage.module.comment.CommentTypes.Comment;
import com.prdmanage.module.comment.CommentTypes.Edit;
import com.prdmanage.module.comment.CommentTypes.Publish;
import com.prdmanage.module.comment.CommentTypes.State;
import com.prdmanage.module.file.FileBindingService;
import com.prdmanage.module.inbox.CommentNotifications;
import com.prdmanage.module.system.OperationAudit;
import java.security.MessageDigest;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

@Service
class CommentService {
    private final CommentMapper comments;
    private final MentionMapper mentions;
    private final CommentViews views;
    private final CommentBody body;
    private final CommentJson json;
    private final CommentNotifications inbox;
    private final FileBindingService files;
    private final ObjectAccessService access;
    private final BusinessClock clock;
    private final TransactionTemplate writes;
    private final OperationAudit audit;

    CommentService(CommentMapper comments, MentionMapper mentions, CommentViews views, CommentBody body,
                   CommentJson json, CommentNotifications inbox, FileBindingService files, ObjectAccessService access,
                   BusinessClock clock, TransactionTemplate transaction, OperationAudit audit) {
        this.comments = comments;
        this.mentions = mentions;
        this.views = views;
        this.body = body;
        this.json = json;
        this.inbox = inbox;
        this.files = files;
        this.access = access;
        this.clock = clock;
        this.audit = audit;
        this.writes = new TransactionTemplate(transaction.getTransactionManager());
        writes.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
    }

    public Comment publish(CurrentUser actor, ObjectKey target, Publish input) {
        boolean archived = access.requireReadable(actor, target).archived();
        if (archived && target.targetType() == com.prdmanage.module.access.TargetType.PERFORMANCE_ADJUSTMENT) {
            throw new com.prdmanage.common.ApiException(org.springframework.http.HttpStatus.CONFLICT,
                    "HISTORICAL_ADJUSTMENT", "历史调整只读");
        }
        body.validate(input.body());
        var attachments = input.attachmentFileIds() == null ? List.<Long>of() : input.attachmentFileIds();
        var request = new Request(json.requestId(input.clientRequestId()),
                json.digest(target, input.parentId(), input.body(), attachments), attachments);
        var existing = replay(actor, target, request, archived);
        if (existing.isPresent()) {
            return existing.get();
        }
        try {
            return writes.execute(status -> insert(actor, target, input, request));
        } catch (DuplicateKeyException conflict) {
            boolean nowArchived = access.requireReadable(actor, target).archived();
            return replay(actor, target, request, nowArchived).orElseThrow(() -> conflict);
        }
    }

    private Optional<Comment> replay(CurrentUser actor, ObjectKey target, Request request, boolean archived) {
        return comments.repeated(actor.id(), request.id()).map(existing -> {
            if (existing.targetType() != target.targetType() || existing.targetId() != target.targetId()
                    || !MessageDigest.isEqual(existing.requestDigest(), request.digest())) {
                throw CommentErrors.requestConflict();
            }
            return views.view(actor, target, existing.id(), archived);
        });
    }

    private Comment insert(CurrentUser actor, ObjectKey target, Publish input, Request request) {
        access.lockWritable(actor, target);
        ThreadPosition position = position(target, input.parentId());
        var prepared = body.prepare(input.body(), Map.of(), actor.id(), position.replyAuthor());
        var now = clock.utcDateTime();
        var fresh = new NewComment(input.parentId(), position.rootId(), position.depth(), actor.id(),
                json.write(prepared.body()), request.id(), request.digest(), now);
        long id = comments.insert(target, fresh);
        if (!request.attachments().isEmpty()) {
            files.bindCommentAttachments(actor, id, request.attachments());
        }
        mentions.sync(id, Map.of(), prepared.snapshots(), now);
        inbox.save(actor.id(), target, id, prepared.reasons(), now);
        audit(actor, target, id, "CREATE");
        return views.view(actor, target, id, false);
    }

    private ThreadPosition position(ObjectKey target, Long parentId) {
        if (parentId == null) {
            return new ThreadPosition(null, 0, null);
        }
        var parent = comments.lock(target, parentId);
        if (parent.state() == State.REMOVED) {
            throw CommentErrors.removed();
        }
        int depth = parent.depth() + 1;
        if (!views.allowsDepth(depth)) {
            throw CommentErrors.depth();
        }
        Long root = parent.rootId() == null ? parent.id() : parent.rootId();
        return new ThreadPosition(root, depth, parent.authorId());
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Comment edit(CurrentUser actor, ObjectKey target, long id, Edit input) {
        body.validate(input.body());
        access.lockWritable(actor, target);
        var original = comments.lock(target, id);
        if (original.authorId() != actor.id()) {
            throw CommentErrors.forbidden();
        }
        if (original.state() == State.REMOVED) {
            throw CommentErrors.removed();
        }
        if (original.version() != input.version()) {
            throw CommentErrors.versionConflict();
        }
        var prior = mentions.snapshots(id);
        var prepared = body.prepare(input.body(), prior, actor.id(), null);
        var now = clock.utcDateTime();
        comments.edit(id, original.version(), json.write(prepared.body()), now);
        mentions.sync(id, prior, prepared.snapshots(), now);
        inbox.save(actor.id(), target, id, prepared.reasons(), now);
        audit(actor, target, id, "UPDATE");
        return views.view(actor, target, id, false);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Comment remove(CurrentUser actor, ObjectKey target, long id) {
        access.lockWritable(actor, target);
        var original = comments.lock(target, id);
        if (original.authorId() != actor.id() && !actor.systemAdmin()) {
            throw CommentErrors.forbidden();
        }
        if (original.state() == State.ACTIVE) {
            var now = clock.utcDateTime();
            comments.remove(id, original.version(), actor.id(), now);
            mentions.sync(id, mentions.snapshots(id), Map.of(), now);
            audit(actor, target, id, "DELETE");
        }
        return views.view(actor, target, id, false);
    }

    private void audit(CurrentUser actor, ObjectKey target, long id, String action) {
        var summary = JsonNodeFactory.instance.objectNode().put("objectType", target.targetType().name())
                .put("objectId", Long.toString(target.targetId()));
        audit.record(actor.id(), "COMMENT", id, action, summary);
    }

    private record Request(byte[] id, byte[] digest, List<Long> attachments) {
    }

    private record ThreadPosition(Long rootId, int depth, Long replyAuthor) {
    }
}
